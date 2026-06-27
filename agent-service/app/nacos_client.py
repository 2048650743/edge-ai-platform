import nacos
import os
import logging
import time
import threading

logger = logging.getLogger(__name__)

NACOS_HEARTBEAT_INTERVAL = 5  # seconds


class NacosClient:
    def __init__(self, server_addr: str, namespace: str, service_name: str, service_ip: str, service_port: int):
        self.server_addr = server_addr
        self.namespace = namespace
        self.service_name = service_name
        self.service_ip = service_ip
        self.service_port = service_port
        self.metadata = {
            "version": "1.0.0",
            "framework": "fastapi",
            "type": "agent",
        }
        self._client = None
        self._running = False
        self._thread = None

    def _get_client(self):
        if self._client is None:
            self._client = nacos.NacosClient(self.server_addr, namespace=self.namespace)
        return self._client

    def register(self):
        client = self._get_client()
        try:
            client.add_naming_instance(
                service_name=self.service_name,
                ip=self.service_ip,
                port=self.service_port,
                cluster_name="DEFAULT",
                weight=1.0,
                metadata=self.metadata,
                enable=True,
                healthy=True,
            )
            logger.info(f"Service {self.service_name} registered to Nacos - {self.service_ip}:{self.service_port}")
            return True
        except Exception as e:
            logger.error(f"Failed to register service to Nacos: {e}")
            return False

    def send_heartbeat(self):
        client = self._get_client()
        try:
            client.send_heartbeat(
                service_name=self.service_name,
                ip=self.service_ip,
                port=self.service_port,
            )
            return True
        except Exception as e:
            logger.warning(f"Nacos heartbeat failed: {e}")
            return False

    def _heartbeat_loop(self):
        logger.info(f"Nacos heartbeat loop started for {self.service_name}")
        retry_count = 0
        while self._running:
            try:
                ok = self.send_heartbeat()
                if not ok:
                    retry_count += 1
                    if retry_count >= 3:
                        logger.warning(f"Nacos heartbeats failed {retry_count}x, re-registering...")
                        self.register()
                        retry_count = 0
                else:
                    retry_count = 0
            except Exception as e:
                logger.warning(f"Nacos heartbeat loop error: {e}")
            time.sleep(NACOS_HEARTBEAT_INTERVAL)

    def start_heartbeat(self):
        if self._running:
            return
        self._running = True
        self._thread = threading.Thread(target=self._heartbeat_loop, daemon=True)
        self._thread.start()

    def stop_heartbeat(self):
        self._running = False
        if self._thread:
            self._thread.join(timeout=10)

    def deregister(self):
        client = self._get_client()
        try:
            client.remove_naming_instance(
                service_name=self.service_name,
                ip=self.service_ip,
                port=self.service_port,
                cluster_name="DEFAULT",
            )
            logger.info(f"Service {self.service_name} deregistered from Nacos")
        except Exception as e:
            logger.error(f"Failed to deregister service from Nacos: {e}")
