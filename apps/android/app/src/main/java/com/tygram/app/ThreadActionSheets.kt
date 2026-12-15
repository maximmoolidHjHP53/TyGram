package com.tygram.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import com.tygram.app.data.ProfileRow
import com.tygram.app.data.ThreadRowModel

@Composable
fun QuotedThreadPreviewCard(
    quotedPost: ThreadRowModel,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF121418))
            .border(1.dp, Color(0xFF262A32), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CircleAvatar(
                initial = quotedPost.author.displayName.take(1),
                sizeDp = 20,
                bgColor = Color(0xFF1D9BF0),
                avatarUrl = quotedPost.author.avatarUrl
            )
            Text(quotedPost.author.displayName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (quotedPost.author.isVerified) {
                Icon(painter = painterResource(id = R.drawable.ic_verified), contentDescription = "Verified", tint = Color.Unspecified, modifier = Modifier.size(14.dp))
            }
            Text("@${quotedPost.author.username}", color = Color(0xFF71767B), fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = quotedPost.content,
            color = Color(0xFFD1D5DB),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 3
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadOptionsBottomSheet(
    post: ThreadRowModel,
    isOwner: Boolean,
    onDismiss: () -> Unit,
    onQuoteClick: () -> Unit,
    onTogglePinClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onBlockAuthorClick: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Quote Thread (Available for all posts)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1C1E22))
                    .clickable {
                        onDismiss()
                        onQuoteClick()
                    }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(painter = painterResource(id = R.drawable.ic_quote), contentDescription = "Quote", tint = Color.White, modifier = Modifier.size(20.dp))
                Column {
                    Text("Quote thread", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("Share this thread with your own commentary", color = Color(0xFF71767B), fontSize = 12.sp)
                }
            }

            if (isOwner) {
                // Pin / Unpin to Profile
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1C1E22))
                        .clickable {
                            onTogglePinClick()
                            onDismiss()
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(painter = painterResource(id = R.drawable.ic_pin), contentDescription = "Pin", tint = Color.White, modifier = Modifier.size(20.dp))
                    Column {
                        Text(if (post.isPinned) "Unpin from profile" else "Pin to profile", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("Highlight this thread at the top of your profile", color = Color(0xFF71767B), fontSize = 12.sp)
                    }
                }

                // Delete Thread
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1C1E22))
                        .clickable {
                            onDeleteClick()
                            onDismiss()
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(painter = painterResource(id = R.drawable.ic_trash), contentDescription = "Delete", tint = Color(0xFFF4212E), modifier = Modifier.size(20.dp))
                    Column {
                        Text("Delete thread", color = Color(0xFFF4212E), style = MaterialTheme.typography.titleMedium)
                        Text("Permanently remove this thread from Supabase", color = Color(0xFF71767B), fontSize = 12.sp)
                    }
                }
            } else {
                // Block User
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1C1E22))
                        .clickable {
                            onBlockAuthorClick()
                            onDismiss()
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(painter = painterResource(id = R.drawable.ic_block), contentDescription = "Block", tint = Color(0xFFF4212E), modifier = Modifier.size(20.dp))
                    Column {
                        Text("Block @${post.author.username}", color = Color(0xFFF4212E), style = MaterialTheme.typography.titleMedium)
                        Text("Hide all threads and replies from this account", color = Color(0xFF71767B), fontSize = 12.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuoteThreadBottomSheet(
    quotedPost: ThreadRowModel,
    currentUser: ProfileRow,
    onDismiss: () -> Unit,
    onPublishQuote: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var commentary by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Cancel", color = Color(0xFF71767B), modifier = Modifier.clickable { onDismiss() })
                Text("Quote thread", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = {
                        if (commentary.isNotBlank()) {
                            onPublishQuote(commentary)
                            onDismiss()
                        }
                    },
                    enabled = commentary.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, disabledContainerColor = Color(0xFF2C2F36)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Post", color = if (commentary.isNotBlank()) Color.Black else Color(0xFF71767B), fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircleAvatar(initial = currentUser.displayName.take(1), sizeDp = 36, bgColor = Color(0xFF2563EB), avatarUrl = currentUser.avatarUrl)
                Column(Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = commentary,
                        onValueChange = { if (it.length <= 500) commentary = it },
                        placeholder = { Text("Add your thoughts...", color = Color(0xFF71767B)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 130.dp)
                    )
                    QuotedThreadPreviewCard(quotedPost = quotedPost, onClick = {})
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
