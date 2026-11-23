"""pgvector 迁移冒烟测试：写入 → 相似检索 → metadata 过滤 → 带分检索 → 计数"""
import asyncio
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from langchain_core.documents import Document
from app.rag import vectorstore as vectorstore_mod
from app.rag.vectorstore import (
    add_documents, similarity_search, similarity_search_with_score, count_documents,
    get_vectorstore,
)

SMOKE_COLLECTION = "smoke_test_pgvector"


async def main():
    # 清场：有上次残留就删集合，并扔掉缓存的实例（让后续重建集合）
    if await count_documents(SMOKE_COLLECTION) > 0:
        await get_vectorstore(SMOKE_COLLECTION).adelete_collection()
        vectorstore_mod._vectorstores.pop(SMOKE_COLLECTION, None)
        print("0. 清场完成（旧 smoke collection 已删）")

    docs = [
        Document(page_content="心电图检查：ST 段抬高提示急性心肌梗死（STEMI），需立即再灌注治疗",
                 metadata={"source": "smoke-1", "category": "test"}),
        Document(page_content="房颤患者心律绝对不齐，第一心音强弱不等，可考虑抗凝治疗",
                 metadata={"source": "smoke-2", "category": "test"}),
    ]
    ids = await add_documents(docs, collection_name=SMOKE_COLLECTION)
    print(f"1. 写入 {len(ids)} 条: {ids}")

    res = await similarity_search("STEMI 心电图表现", k=2, collection_name=SMOKE_COLLECTION)
    print(f"2. 相似检索 Top1: {res[0].page_content[:30]}...")

    resf = await similarity_search("抗凝", k=2, filter={"source": "smoke-2"},
                                   collection_name=SMOKE_COLLECTION)
    ok_filter = bool(resf) and "房颤" in resf[0].page_content
    print(f"3. metadata 过滤检索: {'命中房颤文档 ✅' if ok_filter else resf}")

    scored = await similarity_search_with_score("房颤 心律不齐", k=1,
                                                collection_name=SMOKE_COLLECTION)
    print(f"4. 带分检索 relevance={scored[0][1]:.4f}")

    n = await count_documents(SMOKE_COLLECTION)
    print(f"5. count_documents = {n}")

    assert len(ids) == 2 and ok_filter and n == 2
    print("SMOKE OK ✅")


asyncio.run(main())
