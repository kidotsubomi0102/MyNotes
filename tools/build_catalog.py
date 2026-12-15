#!/usr/bin/env python
"""从 haneoka 公开 API 生成 MY 用的抽卡目录（id → 名称）。

数据来源：https://haneoka.org/api/v1/servers/{intl,jp}/...
  release       → 当前 releaseId
  gacha         → entries（卡池标题/分类）+ history（pools/products/prizes）
  cards         → prefix（卡名）+ characterId
  support-cards → prefix + cardName
  items         → name
  characters    → characterName

输出 assets/catalog.json（zh-CN 优先，缺失回退 en）。
"""
from __future__ import annotations

import json
import os
import sys
from urllib.request import Request, urlopen

BASE = "https://haneoka.org/api/v1/servers"
LOCALES = ("ja", "en", "zh-TW", "zh-CN", "ko")
ZH, EN = LOCALES.index("zh-CN"), LOCALES.index("en")
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "assets", "catalog.json")


def get(url: str):
    last = None
    for _ in range(3):
        try:
            req = Request(url, headers={"accept": "application/json", "user-agent": "MY-catalog-builder"})
            with urlopen(req, timeout=180) as r:
                return json.load(r)
        except Exception as e:  # noqa: BLE001 网络抖动重试
            last = e
    raise last


def pick(values, fallback=""):
    """按 zh-CN → en → ja 取一条本地化文本"""
    if not isinstance(values, list):
        return str(values or fallback)
    for i in (ZH, EN, 0):
        if i < len(values) and str(values[i] or "").strip():
            return str(values[i]).strip()
    return fallback


def main(server: str) -> None:
    release = get(f"{BASE}/{server}/release?projection=identity")["releaseId"]
    print("release", release)
    gacha = get(f"{BASE}/{server}/gacha?release={release}")
    cards = get(f"{BASE}/{server}/cards?release={release}")
    supports = get(f"{BASE}/{server}/support-cards?release={release}")
    items = get(f"{BASE}/{server}/items?release={release}")
    characters = get(f"{BASE}/{server}/characters?release={release}")

    hist = gacha["history"]
    entries = gacha["entries"]
    type_names = items.get("resourceTypes", {}).get("values", {})

    pools = {pid: pick(row.get("title")) for pid, row in entries.items()}
    products = {pid: int(row.get("drawCount") or 0) for pid, row in hist["products"].items()}
    prizes = {pid: [int(row["resourceType"]), int(row["resourceId"]), int(row.get("count") or 1)]
              for pid, row in hist["prizes"].items()}

    def character(cid: int) -> str:
        row = characters.get(str(cid)) or {}
        return pick(row.get("characterName")) or pick(row.get("englishName"))

    res: dict[str, str] = {}
    for rtype, rid, _count in prizes.values():
        key = f"{rtype}:{rid}"
        if key in res:
            continue
        if rtype == 1:  # Item
            res[key] = pick((items.get("items", {}).get(str(rid)) or {}).get("name"))
        elif rtype == 2:  # MemberCard
            row = cards.get(str(rid)) or {}
            prefix, who = pick(row.get("prefix")), character(int(row.get("characterId") or 0))
            res[key] = " - ".join(x for x in (prefix, who) if x)
        elif rtype == 3:  # SupportCard
            row = supports.get(str(rid)) or {}
            prefix, who = pick(row.get("prefix")), pick(row.get("cardName"))
            res[key] = " - ".join(x for x in (prefix, who) if x)
        if not res.get(key):
            res[key] = f"{type_names.get(str(rtype), 'type' + str(rtype))}#{rid}"

    catalog = {
        "schema": "my-gacha-catalog-v1",
        "server": server,
        "release": release,
        "locales": list(LOCALES),
        "pools": pools,
        "products": products,
        "prizes": prizes,
        "resources": res,
    }
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, separators=(",", ":"))
    size = os.path.getsize(OUT)
    named = sum(1 for v in res.values() if not any(v.startswith(t + "#") for t in ("Item", "MemberCard", "SupportCard")))
    print(f"pools {len(pools)} · products {len(products)} · prizes {len(prizes)} · resources {len(res)}（有名 {named}）")
    print(f"写入 {os.path.normpath(OUT)} · {size / 1024:.1f} KB")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "intl")
