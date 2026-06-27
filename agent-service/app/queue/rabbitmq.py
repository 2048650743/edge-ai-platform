import logging
import json
import uuid
from typing import Any, Optional

import aio_pika
from aio_pika import ExchangeType, Message, DeliveryMode

from app.config import settings

logger = logging.getLogger(__name__)

_connection: Optional[aio_pika.RobustConnection] = None
_channel: Optional[aio_pika.RobustChannel] = None

EXCHANGE_NAME = "agent.tasks"
ROUTING_KEY_DIAGNOSIS = "agent.diagnosis"
ROUTING_KEY_REVIEW = "agent.review"
QUEUE_DIAGNOSIS = "agent.diagnosis.queue"
QUEUE_REVIEW = "agent.review.queue"
QUEUE_DLQ = "agent.dlq"


async def get_rabbitmq_connection() -> aio_pika.RobustConnection:
    global _connection
    if _connection is None or _connection.is_closed:
        _connection = await aio_pika.connect_robust(
            settings.RABBITMQ_URL,
            timeout=10,
        )
        logger.info("RabbitMQ connection established")
    return _connection


async def get_channel() -> aio_pika.RobustChannel:
    global _channel
    if _channel is None:
        conn = await get_rabbitmq_connection()
        _channel = await conn.channel()
        await _channel.set_qos(prefetch_count=10)
        logger.info("RabbitMQ channel created with prefetch_count=10")
    return _channel


async def setup_queues():
    channel = await get_channel()

    dlx_exchange = await channel.declare_exchange(
        "agent.dlx", ExchangeType.DIRECT, durable=True
    )

    await channel.declare_queue(QUEUE_DLQ, durable=True)
    await channel.queue_bind(QUEUE_DLQ, "agent.dlx", routing_key="agent.dlq")

    exchange = await channel.declare_exchange(
        EXCHANGE_NAME, ExchangeType.DIRECT, durable=True
    )

    diagnosis_queue = await channel.declare_queue(
        QUEUE_DIAGNOSIS,
        durable=True,
        arguments={
            "x-dead-letter-exchange": "agent.dlx",
            "x-dead-letter-routing-key": "agent.dlq",
            "x-message-ttl": 300000,
        },
    )
    await diagnosis_queue.bind(exchange, routing_key=ROUTING_KEY_DIAGNOSIS)

    review_queue = await channel.declare_queue(
        QUEUE_REVIEW,
        durable=True,
        arguments={
            "x-dead-letter-exchange": "agent.dlx",
            "x-dead-letter-routing-key": "agent.dlq",
            "x-message-ttl": 300000,
        },
    )
    await review_queue.bind(exchange, routing_key=ROUTING_KEY_REVIEW)

    logger.info("RabbitMQ queues and exchanges declared")


async def publish_task(task_type: str, payload: dict, priority: int = 0) -> str:
    channel = await get_channel()
    exchange = await channel.get_exchange(EXCHANGE_NAME)

    task_id = str(uuid.uuid4())
    message_body = json.dumps({
        "task_id": task_id,
        "task_type": task_type,
        "payload": payload,
    }, ensure_ascii=False)

    routing_key = ROUTING_KEY_DIAGNOSIS if task_type == "diagnosis" else ROUTING_KEY_REVIEW

    message = Message(
        body=message_body.encode("utf-8"),
        delivery_mode=DeliveryMode.PERSISTENT,
        priority=priority,
        message_id=task_id,
        content_type="application/json",
    )

    await exchange.publish(message, routing_key=routing_key)
    logger.info(f"Task published: {task_id} type={task_type}")

    return task_id


async def consume_tasks(queue_name: str, callback):
    channel = await get_channel()
    queue = await channel.get_queue(queue_name)

    async def process_message(message: aio_pika.IncomingMessage):
        async with message.process(requeue=False):
            try:
                body = json.loads(message.body.decode("utf-8"))
                await callback(body)
            except Exception as e:
                logger.error(f"Error processing message {message.message_id}: {e}")
                # Message goes to DLQ via x-dead-letter-exchange, no requeue to avoid infinite loop

    await queue.consume(process_message)
    logger.info(f"Consumer started for queue: {queue_name}")


async def close_rabbitmq():
    global _connection, _channel
    if _channel:
        await _channel.close()
        _channel = None
    if _connection:
        await _connection.close()
        _connection = None
    logger.info("RabbitMQ connection closed")
