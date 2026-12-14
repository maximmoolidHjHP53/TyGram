package com.tygram.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tygram.app.data.ThreadPoll

@Composable
fun AnimatedThreadPollCard(
    poll: ThreadPoll,
    onVoteOption: (String) -> Unit
) {
    val totalVotes = poll.totalVotes
    val showResults = poll.hasVoted

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF121418))
            .border(1.dp, Color(0xFF262A32), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Poll Header Badge (Anonymous / Multiple Choice / Quiz)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    poll.isQuiz -> "QUIZ POLL"
                    poll.isMultipleChoice -> "MULTIPLE CHOICE"
                    else -> "POLL"
                },
                color = Color(0xFF38BDF8),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
            Text(
                text = if (totalVotes == 1) "1 vote" else "$totalVotes votes",
                color = Color(0xFF71767B),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Poll Options with Smooth Animated Fill Bars
        poll.options.forEachIndexed { index, option ->
            val isSelected = option.id in poll.selectedOptionIds
            val pct = if (totalVotes > 0) (option.votesCount.toFloat() / totalVotes.toFloat()) else 0f
            val animatedProgress by animateFloatAsState(
                targetValue = if (showResults) pct else 0f,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                label = "poll_bar_${option.id}"
            )

            val isCorrectQuiz = poll.isQuiz && poll.correctOptionIndex == index
            val isWrongSelectedQuiz = poll.isQuiz && showResults && isSelected && !isCorrectQuiz

            val barColor by animateColorAsState(
                targetValue = when {
                    isWrongSelectedQuiz -> Color(0x33F4212E)
                    isCorrectQuiz && showResults -> Color(0x3300BA7C)
                    isSelected -> Color(0x331D9BF0)
                    else -> Color(0xFF1F232B)
                },
                animationSpec = tween(250),
                label = "poll_color_${option.id}"
            )

            val borderColor = when {
                isWrongSelectedQuiz -> Color(0xFFF4212E)
                isCorrectQuiz && showResults -> Color(0xFF00BA7C)
                isSelected -> Color(0xFF1D9BF0)
                else -> Color(0xFF2B303A)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF181B20))
                    .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onVoteOption(option.id) }
            ) {
                // Animated Percentage Fill Bar
                if (animatedProgress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress.coerceIn(0.02f, 1f))
                            .background(barColor)
                    )
                }

                // Option Label, Selection Indicator & Percentage
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isSelected || (isCorrectQuiz && showResults)) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_check_circle),
                                contentDescription = "Selected",
                                tint = when {
                                    isWrongSelectedQuiz -> Color(0xFFF4212E)
                                    isCorrectQuiz && showResults -> Color(0xFF00BA7C)
                                    else -> Color.Unspecified
                                },
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(17.dp)
                                    .clip(if (poll.isMultipleChoice) RoundedCornerShape(5.dp) else CircleShape)
                                    .border(1.5.dp, Color(0xFF536471), if (poll.isMultipleChoice) RoundedCornerShape(5.dp) else CircleShape)
                            )
                        }

                        Text(
                            text = option.label,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }

                    if (showResults) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${(pct * 100).toInt()}%",
                            color = if (isSelected) Color.White else Color(0xFF9CA3AF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
