package com.fhg.business.messaging;

import com.fhg.business.dto.AnalyzeTaskMessage;
import com.fhg.business.service.CaseResultService;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class AnalyzeTaskConsumer {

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
    public void consume(AnalyzeTaskMessage message) {
        caseResultService.consumeAsyncTask(message);
    }
}
