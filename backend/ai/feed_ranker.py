from dataclasses import dataclass
from datetime import datetime, timezone
import math
import json
import sys

@dataclass
class ThreadCandidate:
    thread_id: str
    author_id: str
    content: str
    likes_count: int
    replies_count: int
    reposts_count: int
    created_at_iso: str
    is_following_author: bool = False
    is_verified_author: bool = False

def rank_for_you_feed(candidates: list[ThreadCandidate]) -> list[dict]:
    now = datetime.now(timezone.utc)
    ranked = []

    for item in candidates:
        created_at = datetime.fromisoformat(item.created_at_iso.replace("Z", "+00:00"))
        age_hours = max((now - created_at).total_seconds() / 3600.0, 0.05)

        base_engagement = (
            item.likes_count * 1.0
            + item.replies_count * 3.0
            + item.reposts_count * 2.2
        )
        affinity_multiplier = 1.35 if item.is_following_author else 1.0
        verified_boost = 1.10 if item.is_verified_author else 1.0
        time_decay = math.pow(age_hours + 2.0, 1.45)

        score = round((base_engagement * affinity_multiplier * verified_boost) / time_decay, 4)
        ranked.append({
            "thread_id": item.thread_id,
            "score": score,
            "preview": item.content[:48]
        })

    return sorted(ranked, key=lambda x: x["score"], reverse=True)

if __name__ == "__main__":
    if not sys.stdin.isatty():
        raw = sys.stdin.read().strip()
        if raw:
            payload = json.loads(raw)
            items = [ThreadCandidate(**row) for row in payload]
            print(json.dumps(rank_for_you_feed(items)))
            sys.exit(0)

    now_iso = datetime.now(timezone.utc).isoformat()
    sample_feed = [
        ThreadCandidate("1", "u1", "Welcome to TyGram Threads.", 310, 42, 18, now_iso, True, True),
        ThreadCandidate("2", "u2", "Compiling Rust + Compose on Android 15.", 84, 9, 4, now_iso, False, False),
    ]
    print("Python AI Feed Ranking:", json.dumps(rank_for_you_feed(sample_feed), indent=2))
