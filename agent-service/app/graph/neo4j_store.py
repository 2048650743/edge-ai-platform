import logging
from typing import Any, Dict, List, Optional

from neo4j import AsyncGraphDatabase, AsyncDriver

from app.config import settings

logger = logging.getLogger(__name__)

_driver: Optional[AsyncDriver] = None


async def get_neo4j_driver() -> AsyncDriver:
    global _driver
    if _driver is None:
        _driver = AsyncGraphDatabase.driver(
            settings.NEO4J_URI,
            auth=(settings.NEO4J_USER, settings.NEO4J_PASSWORD),
        )
        logger.info("Neo4j driver initialized")
    return _driver


async def close_neo4j():
    global _driver
    if _driver:
        await _driver.close()
        _driver = None


class MedicalKnowledgeGraph:
    def __init__(self):
        self._driver: Optional[AsyncDriver] = None

    async def _get_driver(self) -> AsyncDriver:
        if self._driver is None:
            self._driver = await get_neo4j_driver()
        return self._driver

    async def initialize_schema(self):
        driver = await self._get_driver()
        async with driver.session() as session:
            await session.run("""
                CREATE CONSTRAINT disease_name IF NOT EXISTS
                FOR (d:Disease) REQUIRE d.name IS UNIQUE
            """)
            await session.run("""
                CREATE CONSTRAINT symptom_name IF NOT EXISTS
                FOR (s:Symptom) REQUIRE s.name IS UNIQUE
            """)
            await session.run("""
                CREATE CONSTRAINT medication_name IF NOT EXISTS
                FOR (m:Medication) REQUIRE m.name IS UNIQUE
            """)
            await session.run("""
                CREATE CONSTRAINT test_name IF NOT EXISTS
                FOR (t:Test) REQUIRE t.name IS UNIQUE
            """)
            await session.run("""
                CREATE CONSTRAINT ecg_finding_name IF NOT EXISTS
                FOR (e:ECGFinding) REQUIRE e.name IS UNIQUE
            """)
            logger.info("Neo4j schema constraints created")

    async def add_disease(self, name: str, properties: Dict[str, Any] = None) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            props = properties or {}
            props["name"] = name
            set_clause = ", ".join(f"d.{k} = ${k}" for k in props.keys())
            await session.run(
                f"MERGE (d:Disease {{name: $name}}) SET {set_clause}",
                **props,
            )

    async def add_symptom(self, name: str, properties: Dict[str, Any] = None) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            props = properties or {}
            props["name"] = name
            set_clause = ", ".join(f"s.{k} = ${k}" for k in props.keys())
            await session.run(
                f"MERGE (s:Symptom {{name: $name}}) SET {set_clause}",
                **props,
            )

    async def add_ecg_finding(self, name: str, properties: Dict[str, Any] = None) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            props = properties or {}
            props["name"] = name
            set_clause = ", ".join(f"e.{k} = ${k}" for k in props.keys())
            await session.run(
                f"MERGE (e:ECGFinding {{name: $name}}) SET {set_clause}",
                **props,
            )

    async def add_medication(self, name: str, properties: Dict[str, Any] = None) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            props = properties or {}
            props["name"] = name
            set_clause = ", ".join(f"m.{k} = ${k}" for k in props.keys())
            await session.run(
                f"MERGE (m:Medication {{name: $name}}) SET {set_clause}",
                **props,
            )

    async def add_test(self, name: str, properties: Dict[str, Any] = None) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            props = properties or {}
            props["name"] = name
            set_clause = ", ".join(f"t.{k} = ${k}" for k in props.keys())
            await session.run(
                f"MERGE (t:Test {{name: $name}}) SET {set_clause}",
                **props,
            )

    async def link_disease_symptom(self, disease: str, symptom: str, weight: float = 1.0) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            await session.run(
                """
                MATCH (d:Disease {name: $disease})
                MATCH (s:Symptom {name: $symptom})
                MERGE (d)-[r:HAS_SYMPTOM]->(s)
                SET r.weight = $weight
                """,
                disease=disease,
                symptom=symptom,
                weight=weight,
            )

    async def link_disease_ecg_finding(self, disease: str, finding: str, weight: float = 1.0) -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            await session.run(
                """
                MATCH (d:Disease {name: $disease})
                MATCH (e:ECGFinding {name: $finding})
                MERGE (d)-[r:PRESENTS_AS]->(e)
                SET r.weight = $weight
                """,
                disease=disease,
                finding=finding,
                weight=weight,
            )

    async def link_disease_medication(self, disease: str, medication: str, treatment_type: str = "treatment") -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            await session.run(
                """
                MATCH (d:Disease {name: $disease})
                MATCH (m:Medication {name: $medication})
                MERGE (d)-[r:TREATED_BY]->(m)
                SET r.type = $treatment_type
                """,
                disease=disease,
                medication=medication,
                treatment_type=treatment_type,
            )

    async def link_disease_test(self, disease: str, test: str, priority: str = "recommended") -> None:
        driver = await self._get_driver()
        async with driver.session() as session:
            await session.run(
                """
                MATCH (d:Disease {name: $disease})
                MATCH (t:Test {name: $test})
                MERGE (d)-[r:DIAGNOSED_BY]->(t)
                SET r.priority = $priority
                """,
                disease=disease,
                test=test,
                priority=priority,
            )

    async def link_diseases(self, disease1: str, disease2: str, relation: str = "RELATED_TO", weight: float = 0.5) -> None:
        allowed_relations = {"RELATED_TO", "COMORBID_WITH", "PROGRESSES_TO", "DIFFERENTIAL_OF"}
        safe_relation = relation if relation in allowed_relations else "RELATED_TO"
        driver = await self._get_driver()
        async with driver.session() as session:
            await session.run(
                f"""
                MATCH (d1:Disease {{name: $disease1}})
                MATCH (d2:Disease {{name: $disease2}})
                MERGE (d1)-[r:{safe_relation}]->(d2)
                SET r.weight = $weight
                """,
                disease1=disease1,
                disease2=disease2,
                weight=weight,
            )

    async def traverse_from_ecg_finding(
        self,
        finding_name: str,
        max_depth: int = 3,
        limit: int = 10,
    ) -> Dict[str, Any]:
        driver = await self._get_driver()
        async with driver.session() as session:
            result = await session.run(
                """
                MATCH path = (e:ECGFinding {name: $finding})-[:PRESENTS_AS*1..2]-(d:Disease)
                OPTIONAL MATCH (d)-[:HAS_SYMPTOM]->(s:Symptom)
                OPTIONAL MATCH (d)-[:TREATED_BY]->(m:Medication)
                OPTIONAL MATCH (d)-[:DIAGNOSED_BY]->(t:Test)
                OPTIONAL MATCH (d)-[:RELATED_TO]->(d2:Disease)
                RETURN d.name AS disease,
                       d.description AS description,
                       d.severity AS severity,
                       collect(DISTINCT s.name) AS symptoms,
                       collect(DISTINCT m.name) AS medications,
                       collect(DISTINCT t.name) AS tests,
                       collect(DISTINCT d2.name) AS related_diseases
                LIMIT $limit
                """,
                finding=finding_name,
                limit=limit,
            )
            records = await result.data()
            return {"finding": finding_name, "diseases": records}

    async def find_differential_diagnosis(
        self,
        symptoms: List[str],
        ecg_findings: List[str],
        limit: int = 5,
    ) -> List[Dict[str, Any]]:
        driver = await self._get_driver()
        async with driver.session() as session:
            result = await session.run(
                """
                MATCH (d:Disease)
                OPTIONAL MATCH (d)-[:HAS_SYMPTOM]->(s:Symptom)
                WHERE s.name IN $symptoms
                WITH d, count(s) AS symptom_match
                OPTIONAL MATCH (d)-[:PRESENTS_AS]->(e:ECGFinding)
                WHERE e.name IN $ecg_findings
                WITH d, symptom_match, count(e) AS ecg_match
                WITH d, symptom_match, ecg_match,
                     symptom_match * 1.0 + ecg_match * 2.0 AS relevance_score
                MATCH (d)-[:HAS_SYMPTOM]->(all_s:Symptom)
                MATCH (d)-[:PRESENTS_AS]->(all_e:ECGFinding)
                WITH d, relevance_score, symptom_match, ecg_match,
                     collect(DISTINCT all_s.name) AS all_symptoms,
                     collect(DISTINCT all_e.name) AS all_ecg_findings
                RETURN d.name AS disease,
                       d.description AS description,
                       d.severity AS severity,
                       relevance_score,
                       symptom_match,
                       ecg_match,
                       all_symptoms,
                       all_ecg_findings
                ORDER BY relevance_score DESC
                LIMIT $limit
                """,
                symptoms=symptoms,
                ecg_findings=ecg_findings,
                limit=limit,
            )
            records = await result.data()
            return records

    async def get_treatment_path(self, disease_name: str) -> Dict[str, Any]:
        driver = await self._get_driver()
        async with driver.session() as session:
            result = await session.run(
                """
                MATCH (d:Disease {name: $disease})
                OPTIONAL MATCH (d)-[:TREATED_BY]->(m:Medication)
                OPTIONAL MATCH (d)-[:DIAGNOSED_BY]->(t:Test)
                OPTIONAL MATCH (d)-[:HAS_SYMPTOM]->(s:Symptom)
                OPTIONAL MATCH (d)-[:RELATED_TO]->(d2:Disease)
                RETURN d.name AS disease,
                       d.description AS description,
                       collect(DISTINCT m.name) AS medications,
                       collect(DISTINCT t.name) AS tests,
                       collect(DISTINCT s.name) AS symptoms,
                       collect(DISTINCT d2.name) AS related_diseases
                """,
                disease=disease_name,
            )
            records = await result.data()
            return records[0] if records else {}


knowledge_graph = MedicalKnowledgeGraph()
