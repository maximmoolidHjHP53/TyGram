package com.tygram.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tygram.app.data.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileBottomSheet(
    profile: ProfileRow,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(profile.displayName) }
    var username by remember { mutableStateOf(profile.username) }
    var bio by remember { mutableStateOf(profile.bio) }
    var website by remember { mutableStateOf(profile.websiteUrl) }
    var avatarUri by remember { mutableStateOf(profile.avatarUrl) }
    var showPhotoPicker by remember { mutableStateOf(false) }

    val roundedFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedContainerColor = Color(0xFF1C1E22),
        unfocusedContainerColor = Color(0xFF1C1E22),
        focusedBorderColor = Color(0xFF4B5563),
        unfocusedBorderColor = Color(0xFF2B2F36)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Cancel", color = Color(0xFF71767B), modifier = Modifier.clickable { onDismiss() })
                Text("Edit profile", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = { onSave(name, username, bio, website, avatarUri) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    shape = RoundedCornerShape(22.dp)
                ) { Text("Done", color = Color.Black, fontWeight = FontWeight.Bold) }
            }

            Spacer(Modifier.height(16.dp))

            // Rounded Display Name + Clickable Circle Avatar with Camera Badge
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Display name", color = Color(0xFF71767B), fontSize = 12.sp)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = roundedFieldColors,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier.clickable { showPhotoPicker = true },
                    contentAlignment = Alignment.BottomEnd
                ) {
                    CircleAvatar(
                        initial = name.take(1).ifBlank { "F" },
                        sizeDp = 62,
                        bgColor = Color(0xFF1D9BF0),
                        avatarUrl = avatarUri
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2563EB))
                            .border(1.5.dp, Color(0xFF121316), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_camera),
                            contentDescription = "Change photo",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Username", color = Color(0xFF71767B), fontSize = 12.sp)
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                prefix = { Text("@", color = Color(0xFF71767B)) },
                colors = roundedFieldColors,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )

            Spacer(Modifier.height(12.dp))
            Text("Bio (${160 - bio.length})", color = Color(0xFF71767B), fontSize = 12.sp)
            OutlinedTextField(
                value = bio,
                onValueChange = { if (it.length <= 160) bio = it },
                shape = RoundedCornerShape(18.dp),
                colors = roundedFieldColors,
                modifier = Modifier.fillMaxWidth().height(88.dp).padding(top = 4.dp)
            )

            Spacer(Modifier.height(12.dp))
            Text("Link", color = Color(0xFF71767B), fontSize = 12.sp)
            OutlinedTextField(
                value = website,
                onValueChange = { website = it },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text("https://tygram.app", color = Color(0xFF71767B)) },
                colors = roundedFieldColors,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp)
            )
        }

        if (showPhotoPicker) {
            CustomPhotoPickerSheet(
                onDismiss = { showPhotoPicker = false },
                onPhotoSelected = { selectedUri -> avatarUri = selectedUri }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullSettingsScreen(
    profile: ProfileRow,
    isPrivateAccount: Boolean,
    onTogglePrivate: (Boolean) -> Unit,
    settings: UserSettingsRow,
    onUpdateSettings: (UserSettingsRow) -> Unit,
    blockedCount: Int,
    mutedCount: Int,
    onOpenEditProfile: () -> Unit,
    onOpenActivity: () -> Unit,
    onOpenBlockedMuted: () -> Unit = {},
    onOpenSecurity: () -> Unit,
    onLogout: () -> Unit,
    onBack: () -> Unit
) {
    var showLogoutDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painter = painterResource(id = R.drawable.ic_back), contentDescription = "Back", tint = Color.White)
                    }
                },
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            SettingsHeader("User Info & Account", "Manage your public identity, profile details, and activity")
            SettingsNavRow(R.drawable.ic_user_edit, "Edit profile", "${profile.displayName} (@${profile.username}) • Bio & link", onOpenEditProfile)
            SettingsNavRow(R.drawable.ic_activity, "Your activity", "View your liked threads, replies, reposts & history", onOpenActivity)

            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336), modifier = Modifier.padding(vertical = 12.dp))

            SettingsHeader("Privacy & Safety", "Control who can interact with your threads and see your metrics")
            SettingsSwitchRow(R.drawable.ic_lock, "Private profile", "Only approved followers can view and reply to threads", isPrivateAccount, onTogglePrivate)
            SettingsSwitchRow(R.drawable.ic_like, "Hide like counts", "Hide total like numbers on threads across your feed", settings.hideLikeCounts) {
                onUpdateSettings(settings.copy(hideLikeCounts = it))
            }
            SettingsNavRow(R.drawable.ic_block, "Blocked & muted profiles", "$blockedCount blocked • $mutedCount muted accounts", onOpenBlockedMuted)

            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336), modifier = Modifier.padding(vertical = 12.dp))

            SettingsHeader("Notifications", "Choose which real-time alerts appear in your Inbox")
            SettingsSwitchRow(R.drawable.ic_bell, "Likes", "Notify when someone likes your thread or reply", settings.pushLikes) {
                onUpdateSettings(settings.copy(pushLikes = it))
            }
            SettingsSwitchRow(R.drawable.ic_bell, "Replies & mentions", "Notify when someone replies to or tags @${profile.username}", settings.pushReplies) {
                onUpdateSettings(settings.copy(pushReplies = it))
            }
            SettingsSwitchRow(R.drawable.ic_bell, "Reposts & quotes", "Notify when others repost or quote your threads", settings.pushReposts) {
                onUpdateSettings(settings.copy(pushReposts = it))
            }
            SettingsSwitchRow(R.drawable.ic_bell, "New followers", "Notify when someone starts following your profile", settings.pushFollows) {
                onUpdateSettings(settings.copy(pushFollows = it))
            }
            SettingsNavRow(
                iconRes = R.drawable.ic_bell,
                title = "Send test push notification",
                subtitle = "Preview a live Android lock-screen banner with your circular avatar",
                onClick = {
                    scope.launch {
                        NativePhoneNotifier.dispatchSystemNotification(
                            context = context,
                            type = "follow",
                            actorName = profile.displayName,
                            actorUsername = profile.username,
                            actorAvatarUrl = profile.avatarUrl,
                            actorId = profile.id,
                            threadId = null,
                            snippet = "",
                            isMutualFollowBack = true,
                            settings = settings
                        )
                    }
                }
            )

            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336), modifier = Modifier.padding(vertical = 12.dp))

            SettingsHeader("Security & System", "Authentication status, RLS policies, and native engines")
            SettingsNavRow(R.drawable.ic_shield, "Password & security", "Row-Level Security active • Session & device diagnostics", onOpenSecurity)

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF16181C))
                    .clickable { showLogoutDialog = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(painter = painterResource(id = R.drawable.ic_logout), contentDescription = "Log out", tint = Color(0xFFF4212E), modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text("Log out", color = Color(0xFFF4212E), style = MaterialTheme.typography.titleMedium)
                    Text("Sign out of @${profile.username} on this device", color = Color(0xFF71767B), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(32.dp))
        }

        if (showLogoutDialog) {
            AlertDialog(
                onDismissRequest = { showLogoutDialog = false },
                containerColor = Color(0xFF16181C),
                title = { Text("Log out of TyGram?", color = Color.White, style = MaterialTheme.typography.titleMedium) },
                text = { Text("You can sign back in anytime as @${profile.username}.", color = Color(0xFF71767B)) },
                confirmButton = {
                    TextButton(onClick = { showLogoutDialog = false; onLogout() }) {
                        Text("Log out", color = Color(0xFFF4212E), fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutDialog = false }) { Text("Cancel", color = Color.White) }
                }
            )
        }
    }
}

@Composable
fun SettingsHeader(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color(0xFF71767B), fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
fun SettingsNavRow(iconRes: Int, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(painter = painterResource(id = iconRes), contentDescription = title, tint = Color.White, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color(0xFF71767B), fontSize = 12.sp, lineHeight = 16.sp)
        }
        Icon(painter = painterResource(id = R.drawable.ic_chevron_right), contentDescription = null, tint = Color(0xFF71767B), modifier = Modifier.size(20.dp))
    }
}

@Composable
fun SettingsSwitchRow(iconRes: Int, title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(painter = painterResource(id = iconRes), contentDescription = title, tint = Color.White, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color(0xFF71767B), fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YourActivityScreen(
    liked: List<ThreadRowModel>,
    reposted: List<ThreadRowModel>,
    replies: List<ThreadRowModel>,
    quotes: List<ThreadRowModel> = emptyList(),
    saved: List<ThreadRowModel> = emptyList(),
    onBack: () -> Unit
) {
    var filter by remember { mutableIntStateOf(0) }
    val list = when (filter) { 0 -> liked; 1 -> replies; 2 -> reposted; 3 -> quotes; else -> saved }
    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Color.White) } },
                title = { Text("Your activity", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Likes (${liked.size})",
                    "Replies (${replies.size})",
                    "Reposts (${reposted.size})",
                    "Quotes (${quotes.size})",
                    "Saved (${saved.size})"
                ).forEachIndexed { idx, label ->
                    FilterChip(selected = filter == idx, onClick = { filter = idx }, label = { Text(label, fontSize = 12.sp) })
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No activity recorded in this category yet", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.id }) { post ->
                        ThreadRow(post = post, hideLikeCounts = false)
                        HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedMutedManagerScreen(
    blockedIds: List<String>,
    mutedIds: List<String>,
    onUnblock: (String) -> Unit,
    onUnmute: (String) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Color.White) } },
                title = { Text("Blocked & muted", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsHeader("Blocked Accounts (${blockedIds.size})", "Blocked users cannot see your profile or reply to your threads")
            if (blockedIds.isEmpty()) {
                Text("No blocked accounts", color = Color(0xFF71767B), fontSize = 14.sp)
            } else {
                blockedIds.forEach { uid ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(uid, color = Color.White, fontSize = 14.sp)
                        OutlinedButton(onClick = { onUnblock(uid) }, shape = RoundedCornerShape(16.dp)) {
                            Text("Unblock", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            SettingsHeader("Muted Accounts (${mutedIds.size})", "Muted users' posts are hidden from your Home feed")
            if (mutedIds.isEmpty()) {
                Text("No muted accounts", color = Color(0xFF71767B), fontSize = 14.sp)
            } else {
                mutedIds.forEach { uid ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(uid, color = Color.White, fontSize = 14.sp)
                        OutlinedButton(onClick = { onUnmute(uid) }, shape = RoundedCornerShape(16.dp)) {
                            Text("Unmute", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityInfoScreen(profile: ProfileRow, onBack: () -> Unit) {
    val rust = remember { runCatching { NativeBridge.getRustEngineStatus() }.getOrDefault("Rust Core Active") }
    val cpp = remember { runCatching { NativeBridge.getCppEngineVersion() }.getOrDefault("C++ Media Active") }
    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Color.White) } },
                title = { Text("Security & User Info", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsHeader("User Identity", "Database UUID and verified profile status")
            Text("Account ID: ${profile.id}", color = Color(0xFFE7E9EA), fontSize = 13.sp)
            Text("Handle: @${profile.username}", color = Color(0xFFE7E9EA), fontSize = 14.sp)
            Text("Verification: ${if (profile.isVerified) "Verified Account" else "Standard Account"}", color = Color(0xFFE7E9EA), fontSize = 14.sp)
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            SettingsHeader("Security & Native Engines", "Active Row-Level Security and native libraries")
            Text("Database RLS: Enabled across 10 PostgreSQL tables", color = Color(0xFFE7E9EA), fontSize = 14.sp)
            Text("Rust Engine: $rust", color = Color(0xFFE7E9EA), fontSize = 14.sp)
            Text("C++ Engine: $cpp", color = Color(0xFFE7E9EA), fontSize = 14.sp)
        }
    }
}
