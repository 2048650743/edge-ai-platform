import nacos
import os
import logging
import asyncio
from typing import Optional

logger = logging.getLogger(__name__)


class NacosClient:
    def __init__(self):
        self.server_addresses = os.getenv('NACOS_SERVER_ADDR', 'localhost:8848')
        self.namespace = os.getenv('NACOS_NAMESPACE', '')
        self.client = nacos.NacosClient(self.server_addresses, namespace=self.namespace)
        
        self.service_name = os.getenv('SERVICE_NAME', 'ai-inference-service')
        self.service_ip = os.getenv('SERVICE_IP', 'localhost')
        self.service_port = int(os.getenv('SERVICE_PORT', '8000'))
        self.metadata = {
            "version": "1.0.0",
            "framework": "fastapi"
        }
        
    def register(self):
        """注册服务到Nacos"""
        try:
            self.client.add_naming_instance(
                service_name=self.service_name,
                ip=self.service_ip,
                port=self.service_port,
                cluster_name="DEFAULT",
                weight=1.0,
                metadata=self.metadata,
                enable=True,
                healthy=True
            )
            logger.info(f"服务 {self.service_name} 注册到Nacos成功 - {self.service_ip}:{self.service_port}")
        except Exception as e:
            logger.error(f"注册服务到Nacos失败: {e}")
    
    def deregister(self):
        """从Nacos注销服务"""
        try:
            self.client.remove_naming_instance(
                service_name=self.service_name,
                ip=self.service_ip,
                port=self.service_port,
                cluster_name="DEFAULT"
            )
            logger.info(f"服务 {self.service_name} 从Nacos注销成功")
        except Exception as e:
            logger.error(f"从Nacos注销服务失败: {e}")
    
    def send_heartbeat(self):
        """发送心跳"""
        try:
            self.client.send_heartbeat(
                service_name=self.service_name,
                ip=self.service_ip,
                port=self.service_port,
                cluster_name="DEFAULT",
                weight=1.0,
                metadata=self.metadata
            )
            logger.debug(f"心跳发送成功 - {self.service_name}")
        except Exception as e:
            logger.error(f"发送心跳失败: {e}")