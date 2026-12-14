import { execFileSync } from "child_process";
import * as path from "path";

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
  is_following_author?: boolean;
  is_verified_author?: boolean;
}

export function validateThreadPost(content: string): { valid: boolean; error?: string } {
  const trimmed = content.trim();
  if (!trimmed) return { valid: false, error: "Thread content cannot be empty." };
  if (trimmed.length > 500) return { valid: false, error: "Thread exceeds 500-character limit." };
  return { valid: true };
}

export function rankFeedViaPythonAI(threads: ThreadPayload[]): unknown {
  const scriptPath = path.resolve(__dirname, "../../ai/feed_ranker.py");
  const candidates = threads.map((t) => ({
    thread_id: t.id,
    author_id: t.author_id,
    content: t.content,
    likes_count: t.likes_count,
    replies_count: t.replies_count,
    reposts_count: t.reposts_count,
    created_at_iso: t.created_at,
    is_following_author: Boolean(t.is_following_author),
    is_verified_author: Boolean(t.is_verified_author),
  }));

  const stdout = execFileSync("python3", [scriptPath], {
    input: JSON.stringify(candidates),
    encoding: "utf-8",
  });
  return JSON.parse(stdout);
}

if (require.main === module) {
  const nowIso = new Date().toISOString();
  const sampleFeed: ThreadPayload[] = [
    {
      id: "10000000-0000-0000-0000-000000000001",
      author_id: "00000000-0000-0000-0000-000000000002",
      content: "Welcome to TyGram — built on Kotlin, Rust, and C++ for zero-lag threads.",
      reply_policy: "everyone",
      likes_count: 310,
      replies_count: 42,
      reposts_count: 18,
      created_at: nowIso,
      is_following_author: true,
      is_verified_author: true,
    },
    {
      id: "10000000-0000-0000-0000-000000000002",
      author_id: "00000000-0000-0000-0000-000000000003",
      content: "Compiling native Rust + Compose directly inside Termux on Android 15 feels unreal.",
      reply_policy: "everyone",
      likes_count: 84,
      replies_count: 9,
      reposts_count: 4,
      created_at: nowIso,
      is_following_author: false,
      is_verified_author: false,
    },
  ];

  console.log("Validation:", validateThreadPost(sampleFeed[0].content));
  console.log("TS -> Python AI Ranked Feed:", JSON.stringify(rankFeedViaPythonAI(sampleFeed), null, 2));
}
