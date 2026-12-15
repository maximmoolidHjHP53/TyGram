package com.tygram.app.data

data class ProfileRow(
    val id: String,
    val username: String,
    val displayName: String,
    val bio: String = "",
    val websiteUrl: String = "",
    val avatarUrl: String = "",
    val isVerified: Boolean = false,
    val isPrivate: Boolean = false,
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val threadsCount: Int = 0
)

data class UserSettingsRow(
    val userId: String,
    val pushLikes: Boolean = true,
    val pushReplies: Boolean = true,
    val pushReposts: Boolean = true,
    val pushFollows: Boolean = true,
    val pushMentions: Boolean = true,
    val whoCanReply: String = "everyone",
    val hideLikeCounts: Boolean = false,
    val sensitiveContentFilter: String = "standard"
)

data class ThreadRowModel(
    val id: String,
    val authorId: String,
    val parentId: String? = null,
    val rootId: String? = null,
    val quoteThreadId: String? = null,
    val content: String,
    val replyPolicy: String = "everyone",
    val repliesCount: Int = 0,
    val repostsCount: Int = 0,
    val likesCount: Int = 0,
    val quotesCount: Int = 0,
    val isPinned: Boolean = false,
    val timeAgo: String = "now",
    // Joined profile & viewer state
    val author: ProfileRow,
    val isLikedByMe: Boolean = false,
    val isRepostedByMe: Boolean = false,
    val poll: ThreadPoll? = null,
    val mediaPaths: List<String> = emptyList(),
    val gifUrl: String? = null,
    val isBookmarkedByMe: Boolean = false
)

data class NotificationRow(
    val id: String,
    val recipientId: String,
    val actor: ProfileRow,
    val type: String, // 'like', 'reply', 'repost', 'quote', 'follow', 'mention'
    val threadId: String? = null,
    val snippet: String = "",
    val isRead: Boolean = false,
    val timeAgo: String = "now"
)

data class PollOption(
    val id: String,
    val label: String,
    val votesCount: Int = 0
)

data class ThreadPoll(
    val question: String,
    val options: List<PollOption>,
    val isMultipleChoice: Boolean = false,
    val isQuiz: Boolean = false,
    val correctOptionIndex: Int? = null,
    val selectedOptionIds: Set<String> = emptySet()
) {
    val totalVotes: Int
        get() = options.sumOf { it.votesCount }

    val hasVoted: Boolean
        get() = selectedOptionIds.isNotEmpty()
}
