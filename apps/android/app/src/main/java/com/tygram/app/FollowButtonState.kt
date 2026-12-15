package com.tygram.app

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
