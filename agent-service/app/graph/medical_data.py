import json
import logging
from typing import Any, Dict, List

from app.graph.neo4j_store import knowledge_graph

logger = logging.getLogger(__name__)

MEDICAL_KNOWLEDGE_DATA = {
    "diseases": [
        {"name": "STEMI", "description": "ST段抬高型心肌梗死，急性冠脉综合征最严重形式", "severity": "HIGH", "icd10": "I21.0"},
        {"name": "NSTEMI", "description": "非ST段抬高型心肌梗死", "severity": "HIGH", "icd10": "I21.4"},
        {"name": "Atrial Fibrillation", "description": "心房颤动，最常见持续性心律失常", "severity": "MEDIUM", "icd10": "I48"},
        {"name": "Ventricular Tachycardia", "description": "室性心动过速，可危及生命", "severity": "HIGH", "icd10": "I47.2"},
        {"name": "Ventricular Fibrillation", "description": "心室颤动，致命性心律失常", "severity": "HIGH", "icd10": "I49.0"},
        {"name": "Atrial Flutter", "description": "心房扑动", "severity": "MEDIUM", "icd10": "I48"},
        {"name": "First Degree AV Block", "description": "一度房室传导阻滞", "severity": "LOW", "icd10": "I44.0"},
        {"name": "Second Degree AV Block Type I", "description": "二度I型房室传导阻滞（文氏现象）", "severity": "MEDIUM", "icd10": "I44.1"},
        {"name": "Second Degree AV Block Type II", "description": "二度II型房室传导阻滞（莫氏II型）", "severity": "HIGH", "icd10": "I44.2"},
        {"name": "Third Degree AV Block", "description": "三度房室传导阻滞（完全性）", "severity": "HIGH", "icd10": "I44.3"},
        {"name": "Right Bundle Branch Block", "description": "右束支传导阻滞", "severity": "LOW", "icd10": "I45.1"},
        {"name": "Left Bundle Branch Block", "description": "左束支传导阻滞", "severity": "MEDIUM", "icd10": "I44.7"},
        {"name": "Sinus Bradycardia", "description": "窦性心动过缓", "severity": "LOW", "icd10": "R00.1"},
        {"name": "Sinus Tachycardia", "description": "窦性心动过速", "severity": "LOW", "icd10": "R00.0"},
        {"name": "Premature Ventricular Contractions", "description": "室性早搏", "severity": "LOW", "icd10": "I49.3"},
        {"name": "Premature Atrial Contractions", "description": "房性早搏", "severity": "LOW", "icd10": "I49.1"},
        {"name": "Hyperkalemia", "description": "高钾血症心电图改变", "severity": "HIGH", "icd10": "E87.5"},
        {"name": "Hypokalemia", "description": "低钾血症心电图改变", "severity": "MEDIUM", "icd10": "E87.6"},
        {"name": "Pericarditis", "description": "心包炎", "severity": "MEDIUM", "icd10": "I30"},
        {"name": "Pulmonary Embolism", "description": "肺栓塞", "severity": "HIGH", "icd10": "I26"},
    ],
    "ecg_findings": [
        {"name": "ST Elevation", "description": "ST段抬高"},
        {"name": "ST Depression", "description": "ST段压低"},
        {"name": "T Wave Inversion", "description": "T波倒置"},
        {"name": "Pathological Q Wave", "description": "病理性Q波"},
        {"name": "Wide QRS", "description": "QRS波增宽"},
        {"name": "Irregular R-R Interval", "description": "R-R间期不规则"},
        {"name": "Absent P Waves", "description": "P波消失"},
        {"name": "Sawtooth Pattern", "description": "锯齿波形态"},
        {"name": "Prolonged PR Interval", "description": "PR间期延长"},
        {"name": "Delta Wave", "description": "Delta波（预激综合征）"},
        {"name": "Peaked T Waves", "description": "尖峰T波"},
        {"name": "U Wave", "description": "U波出现"},
        {"name": "Electrical Alternans", "description": "电交替现象"},
        {"name": "S1Q3T3 Pattern", "description": "S1Q3T3模式"},
        {"name": "PR Elevation", "description": "PR段抬高"},
    ],
    "symptoms": [
        {"name": "Chest Pain", "description": "胸痛"},
        {"name": "Palpitations", "description": "心悸"},
        {"name": "Dyspnea", "description": "呼吸困难"},
        {"name": "Syncope", "description": "晕厥"},
        {"name": "Dizziness", "description": "头晕"},
        {"name": "Diaphoresis", "description": "出汗"},
        {"name": "Fatigue", "description": "乏力"},
        {"name": "Nausea", "description": "恶心"},
    ],
    "medications": [
        {"name": "Aspirin", "description": "阿司匹林", "category": "antiplatelet"},
        {"name": "Heparin", "description": "肝素", "category": "anticoagulant"},
        {"name": "Amiodarone", "description": "胺碘酮", "category": "antiarrhythmic"},
        {"name": "Atropine", "description": "阿托品", "category": "anticholinergic"},
        {"name": "Beta Blocker", "description": "β受体阻滞剂", "category": "antiarrhythmic"},
        {"name": "Calcium Channel Blocker", "description": "钙通道阻滞剂", "category": "antiarrhythmic"},
        {"name": "Nitroglycerin", "description": "硝酸甘油", "category": "vasodilator"},
        {"name": "Warfarin", "description": "华法林", "category": "anticoagulant"},
        {"name": "Lidocaine", "description": "利多卡因", "category": "antiarrhythmic"},
    ],
    "tests": [
        {"name": "12-lead ECG", "description": "12导联心电图"},
        {"name": "Cardiac Biomarkers", "description": "心肌标志物（Troponin/CK-MB）"},
        {"name": "Echocardiography", "description": "超声心动图"},
        {"name": "Coronary Angiography", "description": "冠脉造影"},
        {"name": "CT Angiography", "description": "CT血管造影"},
        {"name": "Holter Monitor", "description": "动态心电图"},
        {"name": "Electrophysiology Study", "description": "电生理检查"},
        {"name": "Chest X-ray", "description": "胸片"},
        {"name": "Blood Gas Analysis", "description": "血气分析"},
        {"name": "D-dimer", "description": "D-二聚体"},
    ],
}

DISEASE_RELATIONSHIPS = [
    ("STEMI", "ST Elevation", 2.0),
    ("STEMI", "Pathological Q Wave", 1.8),
    ("STEMI", "T Wave Inversion", 1.5),
    ("STEMI", "Chest Pain", 2.0),
    ("STEMI", "Diaphoresis", 1.5),
    ("STEMI", "Dyspnea", 1.3),
    ("STEMI", "Aspirin", "treatment"),
    ("STEMI", "Heparin", "treatment"),
    ("STEMI", "Nitroglycerin", "treatment"),
    ("STEMI", "12-lead ECG", "essential"),
    ("STEMI", "Cardiac Biomarkers", "essential"),
    ("STEMI", "Coronary Angiography", "recommended"),

    ("NSTEMI", "ST Depression", 2.0),
    ("NSTEMI", "T Wave Inversion", 1.5),
    ("NSTEMI", "Chest Pain", 2.0),
    ("NSTEMI", "Aspirin", "treatment"),
    ("NSTEMI", "Heparin", "treatment"),
    ("NSTEMI", "Cardiac Biomarkers", "essential"),

    ("Atrial Fibrillation", "Irregular R-R Interval", 2.0),
    ("Atrial Fibrillation", "Absent P Waves", 2.0),
    ("Atrial Fibrillation", "Palpitations", 1.8),
    ("Atrial Fibrillation", "Dyspnea", 1.2),
    ("Atrial Fibrillation", "Dizziness", 1.0),
    ("Atrial Fibrillation", "Beta Blocker", "rate_control"),
    ("Atrial Fibrillation", "Warfarin", "anticoagulation"),
    ("Atrial Fibrillation", "Amiodarone", "rhythm_control"),

    ("Ventricular Tachycardia", "Wide QRS", 2.0),
    ("Ventricular Tachycardia", "Palpitations", 1.5),
    ("Ventricular Tachycardia", "Syncope", 1.8),
    ("Ventricular Tachycardia", "Amiodarone", "treatment"),
    ("Ventricular Tachycardia", "Lidocaine", "treatment"),

    ("Ventricular Fibrillation", "Irregular R-R Interval", 2.0),
    ("Ventricular Fibrillation", "Wide QRS", 2.0),
    ("Ventricular Fibrillation", "Syncope", 2.0),

    ("Hyperkalemia", "Peaked T Waves", 2.0),
    ("Hyperkalemia", "Wide QRS", 1.5),
    ("Hyperkalemia", "Cardiac Biomarkers", "recommended"),

    ("Hypokalemia", "U Wave", 2.0),
    ("Hypokalemia", "Palpitations", 1.0),

    ("Pericarditis", "ST Elevation", 1.5),
    ("Pericarditis", "PR Elevation", 1.8),
    ("Pericarditis", "Chest Pain", 1.5),
    ("Pericarditis", "Echocardiography", "recommended"),

    ("Pulmonary Embolism", "S1Q3T3 Pattern", 1.8),
    ("Pulmonary Embolism", "T Wave Inversion", 1.0),
    ("Pulmonary Embolism", "Dyspnea", 2.0),
    ("Pulmonary Embolism", "Syncope", 1.5),
    ("Pulmonary Embolism", "D-dimer", "essential"),
    ("Pulmonary Embolism", "CT Angiography", "essential"),

    ("First Degree AV Block", "Prolonged PR Interval", 2.0),
    ("Second Degree AV Block Type I", "Prolonged PR Interval", 1.5),
    ("Second Degree AV Block Type II", "Prolonged PR Interval", 1.5),
    ("Third Degree AV Block", "Prolonged PR Interval", 1.0),
    ("Third Degree AV Block", "Syncope", 1.8),
    ("Third Degree AV Block", "Atropine", "treatment"),

    ("Right Bundle Branch Block", "Wide QRS", 1.0),
    ("Left Bundle Branch Block", "Wide QRS", 1.5),

    ("Atrial Flutter", "Sawtooth Pattern", 2.0),
    ("Atrial Flutter", "Palpitations", 1.5),

    ("Sinus Bradycardia", "Dizziness", 1.0),
    ("Sinus Tachycardia", "Palpitations", 1.0),

    ("Premature Ventricular Contractions", "Wide QRS", 1.0),
    ("Premature Atrial Contractions", "Irregular R-R Interval", 1.0),
]

DISEASE_DISEASE_RELATIONS = [
    ("STEMI", "NSTEMI", "DIFFERENTIAL", 0.9),
    ("STEMI", "Pericarditis", "DIFFERENTIAL", 0.6),
    ("Atrial Fibrillation", "Atrial Flutter", "RELATED_TO", 0.8),
    ("Ventricular Tachycardia", "Ventricular Fibrillation", "PROGRESSES_TO", 0.7),
    ("Second Degree AV Block Type II", "Third Degree AV Block", "PROGRESSES_TO", 0.6),
    ("First Degree AV Block", "Second Degree AV Block Type I", "PROGRESSES_TO", 0.3),
    ("Hyperkalemia", "Ventricular Fibrillation", "CAUSES", 0.5),
    ("Pulmonary Embolism", "Atrial Fibrillation", "COMPLICATES", 0.3),
]


async def initialize_medical_graph():
    logger.info("Initializing medical knowledge graph...")

    await knowledge_graph.initialize_schema()

    for disease in MEDICAL_KNOWLEDGE_DATA["diseases"]:
        await knowledge_graph.add_disease(disease["name"], {
            "description": disease.get("description", ""),
            "severity": disease.get("severity", "LOW"),
            "icd10": disease.get("icd10", ""),
        })

    for finding in MEDICAL_KNOWLEDGE_DATA["ecg_findings"]:
        await knowledge_graph.add_ecg_finding(finding["name"], {
            "description": finding.get("description", ""),
        })

    for symptom in MEDICAL_KNOWLEDGE_DATA["symptoms"]:
        await knowledge_graph.add_symptom(symptom["name"], {
            "description": symptom.get("description", ""),
        })

    for med in MEDICAL_KNOWLEDGE_DATA["medications"]:
        await knowledge_graph.add_medication(med["name"], {
            "description": med.get("description", ""),
            "category": med.get("category", ""),
        })

    for test in MEDICAL_KNOWLEDGE_DATA["tests"]:
        await knowledge_graph.add_test(test["name"], {
            "description": test.get("description", ""),
        })

    for rel in DISEASE_RELATIONSHIPS:
        disease_name = rel[0]
        target = rel[1]
        weight_or_type = rel[2]

        target_type = _classify_entity(target)
        if target_type == "ecg_finding":
            await knowledge_graph.link_disease_ecg_finding(disease_name, target, weight=weight_or_type)
        elif target_type == "symptom":
            await knowledge_graph.link_disease_symptom(disease_name, target, weight=weight_or_type)
        elif target_type == "medication":
            await knowledge_graph.link_disease_medication(disease_name, target, treatment_type=weight_or_type)
        elif target_type == "test":
            await knowledge_graph.link_disease_test(disease_name, target, priority=weight_or_type)

    for rel in DISEASE_DISEASE_RELATIONS:
        await knowledge_graph.link_diseases(rel[0], rel[1], relation=rel[2], weight=rel[3])

    logger.info(
        f"Medical knowledge graph initialized: "
        f"{len(MEDICAL_KNOWLEDGE_DATA['diseases'])} diseases, "
        f"{len(MEDICAL_KNOWLEDGE_DATA['ecg_findings'])} ECG findings, "
        f"{len(MEDICAL_KNOWLEDGE_DATA['symptoms'])} symptoms, "
        f"{len(MEDICAL_KNOWLEDGE_DATA['medications'])} medications, "
        f"{len(MEDICAL_KNOWLEDGE_DATA['tests'])} tests"
    )


def _classify_entity(name: str) -> str:
    ecg_findings = {f["name"] for f in MEDICAL_KNOWLEDGE_DATA["ecg_findings"]}
    symptoms = {s["name"] for s in MEDICAL_KNOWLEDGE_DATA["symptoms"]}
    medications = {m["name"] for m in MEDICAL_KNOWLEDGE_DATA["medications"]}
    tests = {t["name"] for t in MEDICAL_KNOWLEDGE_DATA["tests"]}

    if name in ecg_findings:
        return "ecg_finding"
    elif name in symptoms:
        return "symptom"
    elif name in medications:
        return "medication"
    elif name in tests:
        return "test"
    return "unknown"
