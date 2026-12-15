#!/usr/bin/env python3
import os, re, sys, shutil

ROOT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else ".")
BASE = "apps/android/app/src/main/java/com/tygram/app"
REPO = os.path.join(ROOT, BASE, "data", "TyGramRepository.kt")
NAV = os.path.join(ROOT, BASE, "NavigationAndDetailScreens.kt")
MAIN = os.path.join(ROOT, BASE, "MainActivity.kt")
NEW = os.path.join(ROOT, BASE, "FollowButtonState.kt")
BACKUP = os.path.join(ROOT, ".follow_fix_backup")

def die(msg):
    sys.exit("[follow-fix] " + msg + " Nothing was written.")

def flex(text):
    return r"\s+".join(re.escape(p) for p in text.split())

def find_one(src, anchor, label):
    ms = list(re.finditer(flex(anchor), src))
    if len(ms) != 1:
        die(f"anchor '{label}' matched {len(ms)} times (expected 1).")
    return ms[0]

def insert_after(src, anchor, add, label):
    m = find_one(src, anchor, label)
    return src[:m.end()] + "\n" + add + src[m.end():]

def insert_before(src, anchor, add, label):
    m = find_one(src, anchor, label)
    start = src.rfind("\n", 0, m.start()) + 1
    return src[:start] + add + "\n" + src[start:]

def replace(src, old, new, label):
    find_one(src, old, label)
    return re.sub(flex(old), lambda _: new, src, count=1)

REPO_HELPERS = """    /** Accounts that follow the current user. Mirror image of followingUserIds. */
    suspend fun reloadFollowerIds() {
        val uid = currentUser.value.id
        if (uid.isBlank()) return
        val list = SupabaseRemoteClient.fetchFollowersFlat(uid, supabaseAccessToken.value)
        withContext(Dispatchers.Main) {
            followerUserIds.clear()
            followerUserIds.addAll(list.map { it.id })
        }
    }

    /** True when the account follows the current user. */
    fun followsYou(userId: String): Boolean = userId in followerUserIds
"""

FOLLOW_STATE_KT = """package com.tygram.app

/** Single place that decides which follow button a profile or list row shows. */
enum class FollowUiState { FOLLOW, FOLLOW_BACK, FOLLOWING }

fun followUiState(isFollowing: Boolean, followsYou: Boolean): FollowUiState = when {
    isFollowing -> FollowUiState.FOLLOWING
    followsYou -> FollowUiState.FOLLOW_BACK
    else -> FollowUiState.FOLLOW
}

fun followLabel(state: FollowUiState): String = when (state) {
    FollowUiState.FOLLOW -> "Follow"
    FollowUiState.FOLLOW_BACK -> "Follow back"
    FollowUiState.FOLLOWING -> "Following"
}
"""

def main():
    for p in (REPO, NAV, MAIN):
        if not os.path.isfile(p):
            die(f"missing file {p}. Run this from the TyGram repo root.")
    read = lambda p: open(p, encoding="utf-8").read()
    repo, nav, main = read(REPO), read(NAV), read(MAIN)

    # 1. Repository: load followers, expose followsYou()
    if "followerUserIds" not in repo:
        repo = insert_after(repo, "val followingUserIds = mutableStateListOf<String>()",
                            "    val followerUserIds = mutableStateListOf<String>()", "followingUserIds decl")
        repo = insert_before(repo, "fun findExactUserMatch(rawQuery: String): ProfileRow? {",
                             REPO_HELPERS, "findExactUserMatch")
        repo = insert_before(repo, "refreshAllFromSupabase()\n        }\n    }\n\n    private val refreshMutex",
                             "            reloadFollowerIds()", "sign-in refresh")
        repo = insert_before(repo, "StartupCoordinator.isRevalidating = false\n    }\n\n    suspend fun reloadNotifications()",
                             "        reloadFollowerIds()", "refresh end")
        repo = insert_after(repo, "suspend fun reloadNotifications() {",
                            "        reloadFollowerIds()", "reloadNotifications")

    # 2. Profile screen: real follower count, Follow / Follow back / Following
    if "followUiState" not in nav:
        nav = insert_after(nav, "isFollowing: Boolean,", "    followsYou: Boolean = false,", "profile param")
        nav = insert_before(nav, "if (isCurrentUser) {",
                            "                    val followState = followUiState(isFollowing, followsYou)", "button block")
        nav = replace(nav, 'text = "${profile.followersCount + if (isFollowing) 1 else 0} followers",',
                      'text = "${profile.followersCount} followers",', "followers count")
        nav = replace(nav, "containerColor = if (isFollowing) Color(0xFF16181C) else Color.White",
                      "containerColor = if (followState == FollowUiState.FOLLOWING) Color(0xFF16181C) else Color.White",
                      "profile container")
        nav = replace(nav, "border = if (isFollowing) BorderStroke(1.dp, Color(0xFF2F3336)) else null,",
                      "border = if (followState == FollowUiState.FOLLOWING) BorderStroke(1.dp, Color(0xFF2F3336)) else null,",
                      "profile border")
        nav = replace(nav, 'text = if (isFollowing) "Following" else "Follow",',
                      "text = followLabel(followState),", "profile label")
        nav = replace(nav, "color = if (isFollowing) Color.White else Color.Black,",
                      "color = if (followState == FollowUiState.FOLLOWING) Color.White else Color.Black,", "profile text color")
        nav = insert_after(nav, "followingIds: List<String>,",
                           "    followerIds: List<String> = emptyList(),", "followers screen param")
        nav = replace(nav, 'text = if (isFollowingPerson) "Following" else "Follow",',
                      "text = followLabel(followUiState(isFollowingPerson, person.id in followerIds)),", "followers row label")

    # 3. MainActivity: pass follower state into the screens
    if "followsYou(" not in main:
        main = insert_after(main, "isFollowing = targetProfile.id in repo.followingUserIds,",
                            "                                followsYou = repo.followsYou(targetProfile.id),", "profile call")
        main = replace(main, 'text = if (isFollowing) "Following" else "Follow",',
                       "text = followLabel(followUiState(isFollowing, repo.followsYou(exactUser.id))),", "search label")
        main = insert_after(main, "followingIds = repo.followingUserIds,",
                            "                                followerIds = repo.followerUserIds.toList(),", "followers call")

    # Write everything only after all anchors matched
    os.makedirs(BACKUP, exist_ok=True)
    for p in (REPO, NAV, MAIN):
        shutil.copy2(p, os.path.join(BACKUP, os.path.basename(p)))
    if not os.path.exists(NEW):
        open(NEW, "w", encoding="utf-8").write(FOLLOW_STATE_KT)
    open(REPO, "w", encoding="utf-8").write(repo)
    open(NAV, "w", encoding="utf-8").write(nav)
    open(MAIN, "w", encoding="utf-8").write(main)
    print("[follow-fix] Done. Originals backed up in .follow_fix_backup/. Now build and test.")

if __name__ == "__main__":
    main()
