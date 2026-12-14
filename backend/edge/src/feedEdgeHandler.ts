export interface ThreadPayload {
  id: string;
  author_id: string;
  parent_id?: string | null;
  content: string;
  reply_policy: "everyone" | "following" | "mentioned";
  likes_count: number;
  replies_count: number;
  reposts_count: number;
  created_at: string;
}

export function validateThreadPost(content: string): { valid: boolean; error?: string } {
  const trimmed = content.trim();
  if (!trimmed) {
    return { valid: false, error: "Thread content cannot be empty." };
  }
  if (trimmed.length > 500) {
    return { valid: false, error: "Thread exceeds 500-character limit." };
  }
  return { valid: true };
}

export function computeHotScore(thread: ThreadPayload, nowMs: number = Date.now()): number {
  const ageHours = Math.max((nowMs - new Date(thread.created_at).getTime()) / 3_600_000, 0.1);
  const engagement = thread.likes_count * 1.0 + thread.replies_count * 2.5 + thread.reposts_count * 2.0;
  return Number((engagement / Math.pow(ageHours + 2, 1.5)).toFixed(4));
}

// Local smoke test
if (require.main === module) {
  const sample: ThreadPayload = {
    id: "10000000-0000-0000-0000-000000000001",
    author_id: "00000000-0000-0000-0000-000000000002",
    content: "Welcome to TyGram — built on Kotlin, Rust, and C++ for zero-lag threads.",
    reply_policy: "everyone",
    likes_count: 310,
    replies_count: 42,
    reposts_count: 18,
    created_at: new Date(Date.now() - 120_000).toISOString(),
  };
  console.log("Validation:", validateThreadPost(sample.content));
  console.log("Edge Hot Score:", computeHotScore(sample));
}
