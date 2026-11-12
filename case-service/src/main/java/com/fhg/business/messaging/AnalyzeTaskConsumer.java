package com.fhg.business.messaging;

import com.fhg.business.dto.AnalyzeTaskMessage;
import com.fhg.business.service.CaseResultService;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class AnalyzeTaskConsumer {

    private static final Logger logger = LoggerFactory.getLogger(AnalyzeTaskConsumer.class);

    private final CaseResultService caseResultService;

    public AnalyzeTaskConsumer(CaseResultService caseResultService) {
        this.caseResultService = caseResultService;
    }

    @RabbitListener(
            bindings = @QueueBinding(
                    value = @Queue(value = "ecg.analyze.queue", durable = "true"),
                    exchange = @Exchange(value = "ecg.analyze.exchange", type = "topic"),
                    key = "ecg.analyze.routing.#"
            ),
            concurrency = "4-10",
            ackMode = "MANUAL"
    )
    public void consume(AnalyzeTaskMessage message, Channel channel,
                        @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag,
                        @Header(AmqpHeaders.REDELIVERED) boolean redelivered) throws IOException {
        try {
            caseResultService.consumeAsyncTask(message);
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            Throwable root = rootCause(e);
            boolean terminal = root instanceof IllegalArgumentException
                    || root instanceof IllegalStateException;
            logger.error("Async task consumption failed: requestId={}, terminal={}, error={}",
                    message.request() != null ? message.request().requestId() : null,
                    terminal, root.getMessage(), e);
            if (terminal) {
                // 终态业务失败（参数非法/配额不足/推理空结果，业务层已落库 FAILED 或无需落库）：
                // 重投必然再次失败，直接丢弃
                channel.basicNack(deliveryTag, false, false);
            } else {
                // 瞬时基础设施异常（Redis/DB/推理服务抖动）：重回队列稍后重试；
                // 消费链路对同一 requestId 幂等（布隆过滤器 + 结果缓存 + upsert），重复投递安全。
                // 有界重试：重投过的消息再次失败即放弃，避免基础设施持续故障时的无限热点循环
                // （更完整的方案是 TTL 死信队列带退避延迟）
                channel.basicNack(deliveryTag, false, !redelivered);
            }
        }
    }

    /**
     * CompletableFuture.join() 会将业务异常包装为 CompletionException(RuntimeException(原始异常))，
     * ACK 分流前需解出根因
     */
    private static Throwable rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
