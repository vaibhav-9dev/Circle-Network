package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.PostUi
import com.example.data.StoryUi
import com.example.relay.GenericPushNotification
import com.example.ui.components.EncryptionPill
import com.example.ui.components.InitialsAvatar
import com.example.ui.components.formatRelativeTime
import com.example.ui.components.formatRemainingTtl
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineSubtle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.VerifiedEmerald
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    currentUsername: String,
    posts: List<PostUi>,
    stories: List<StoryUi>,
    notifications: List<GenericPushNotification>,
    onCreatePost: (String, Uri?) -> Unit,
    onCreateStory: (String) -> Unit,
    onToggleLike: (PostUi) -> Unit,
    onAddComment: (String, String) -> Unit,
    onMarkStoryViewed: (String) -> Unit,
    onOpenVault: () -> Unit,
) {
    var showComposer by remember { mutableStateOf(false) }
    var showStoryComposer by remember { mutableStateOf(false) }
    var activeStory by remember { mutableStateOf<StoryUi?>(null) }
    var commentTargetPost by remember { mutableStateOf<PostUi?>(null) }
    var showNotificationsSheet by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = ObsidianBg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showComposer = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = "New encrypted post") },
                text = { Text("Post") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("new_post_fab"),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CIRCLE",
                            style = MaterialTheme.typography.titleLarge.copy(letterSpacing = 4.sp),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Private space · @$currentUsername",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    EncryptionPill(
                        label = "E2EE",
                        modifier = Modifier
                            .clickable { onOpenVault() }
                            .testTag("feed_e2ee_pill"),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = { showNotificationsSheet = true },
                        modifier = Modifier.testTag("notifications_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = "Generic notifications",
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
            }

            // 24h Expiring Stories Strip
            item {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable { showStoryComposer = true }
                                .testTag("add_story_button"),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Add 24 hour story",
                                    tint = AmethystPrimary,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Your story",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(stories, key = { it.storyId }) { story ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable {
                                    activeStory = story
                                    onMarkStoryViewed(story.storyId)
                                }
                                .testTag("story_item_${story.storyId}"),
                        ) {
                            InitialsAvatar(
                                username = story.authorUsername,
                                size = 62.dp,
                                highlightRing = !story.isViewed,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = story.authorUsername,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(
                    color = HairlineSubtle,
                    modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                )
            }

            if (posts.isEmpty()) {
                item {
                    EmptyVaultCard(
                        title = "Your private feed is quiet",
                        subtitle = "Share an encrypted note or photo with the people you invited.",
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                }
            } else {
                items(posts, key = { it.postId }) { post ->
                    PostCard(
                        post = post,
                        onToggleLike = { onToggleLike(post) },
                        onOpenComments = { commentTargetPost = post },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    if (showComposer) {
        PostComposerSheet(
            onDismiss = { showComposer = false },
            onSubmit = { caption, uri ->
                onCreatePost(caption, uri)
                showComposer = false
            },
        )
    }

    if (showStoryComposer) {
        StoryComposerDialog(
            onDismiss = { showStoryComposer = false },
            onSubmit = { caption ->
                onCreateStory(caption)
                showStoryComposer = false
            },
        )
    }

    activeStory?.let { story ->
        StoryViewerDialog(
            story = story,
            onDismiss = { activeStory = null },
        )
    }

    commentTargetPost?.let { post ->
        val freshPost = posts.firstOrNull { it.postId == post.postId } ?: post
        CommentsSheet(
            post = freshPost,
            onDismiss = { commentTargetPost = null },
            onAddComment = { text -> onAddComment(freshPost.postId, text) },
        )
    }

    if (showNotificationsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNotificationsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Notifications",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Push notifications never expose sender content or message plaintext.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (notifications.isEmpty()) {
                    Text(
                        text = "No new private alerts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                } else {
                    notifications.take(10).forEach { n ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = AmethystPrimary, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(n.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
                                    Text(formatRelativeTime(n.createdAtMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun PostCard(
    post: PostUi,
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, HairlineBorder),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InitialsAvatar(username = post.authorUsername, size = 40.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "@${post.authorUsername}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (post.authorVerified) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = "Verified member",
                                tint = VerifiedEmerald,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        text = "${formatRelativeTime(post.createdAtMs)} · encrypted locally",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "Encrypted post",
                    tint = AmethystPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }

            if (post.caption.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            when (post.mediaType) {
                "PHOTO_DRAWABLE" -> {
                    val resId = when (post.mediaRef) {
                        "twilight" -> R.drawable.img_post_twilight_1798643042953
                        "desk" -> R.drawable.img_post_desk_1798643057797
                        else -> null
                    }
                    if (resId != null) {
                        val previewPainter = if (LocalInspectionMode.current) painterResource(resId) else null
                        Spacer(modifier = Modifier.height(12.dp))
                        AsyncImage(
                            model = resId,
                            contentDescription = "Encrypted circle photo",
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                    }
                }
                "PHOTO_FILE" -> {
                    post.mediaRef?.let { path ->
                        val file = File(path)
                        if (file.exists()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            AsyncImage(
                                model = file,
                                contentDescription = "Client-encrypted user photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                        }
                    }
                }
            }

            if (post.mediaSha256Hex != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "CEK SHA-256: ${post.mediaSha256Hex.take(16)}…",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = HairlineSubtle)
            Spacer(modifier = Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.testTag("like_post_${post.postId}"),
                ) {
                    Icon(
                        imageVector = if (post.likedByMe) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (post.likedByMe) "Unlike post" else "Like post",
                        tint = if (post.likedByMe) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${post.likesCount}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(12.dp))
                IconButton(
                    onClick = onOpenComments,
                    modifier = Modifier.testTag("comment_post_${post.postId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = "Comments",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${post.comments.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun EmptyVaultCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_vault_1798643041345)
    } else null

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, HairlineBorder),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AsyncImage(
                model = R.drawable.img_empty_vault_1798643041345,
                contentDescription = "Encrypted vault illustration",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Spacer(modifier = Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostComposerSheet(
    onDismiss: () -> Unit,
    onSubmit: (String, Uri?) -> Unit,
) {
    var caption by remember { mutableStateOf("") }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> selectedUri = uri }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "New encrypted post",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Photos are encrypted on-device with a random 256-bit CEK before leaving your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it },
                placeholder = { Text("Share something with your circle…") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("post_caption_input"),
            )
            if (selectedUri != null) {
                Surface(
                    color = AmethystContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = AmethystPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Photo selected · will encrypt with AES-256-GCM",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { selectedUri = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove photo", tint = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Photo")
                }
                Button(
                    onClick = { onSubmit(caption, selectedUri) },
                    enabled = caption.isNotBlank() || selectedUri != null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("submit_post_button"),
                ) {
                    Text("Encrypt & post")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StoryComposerDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var caption by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text("New 24h story") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Expires automatically after 24 hours. Stored encrypted locally.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    placeholder = { Text("What's happening right now?") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("story_caption_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(caption) },
                enabled = caption.isNotBlank(),
                modifier = Modifier.testTag("submit_story_button"),
            ) { Text("Share") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun StoryViewerDialog(
    story: StoryUi,
    onDismiss: () -> Unit,
) {
    val bgRes = if (story.mediaRef == "twilight") R.drawable.img_post_twilight_1798643042953 else null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InitialsAvatar(username = story.authorUsername, size = 32.dp)
                Column {
                    Text("@${story.authorUsername}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        formatRemainingTtl(story.expiresAtMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmethystPrimary,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (bgRes != null) {
                    AsyncImage(
                        model = bgRes,
                        contentDescription = "Story photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 3f)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(AmethystContainer, MaterialTheme.colorScheme.surfaceContainer)
                            )
                        )
                        .padding(16.dp),
                ) {
                    Text(
                        text = story.caption,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(
    post: PostUi,
    onDismiss: () -> Unit,
    onAddComment: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Encrypted comments", style = MaterialTheme.typography.titleLarge)
            if (post.comments.isEmpty()) {
                Text(
                    "No comments yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                post.comments.forEach { c ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("@${c.authorUsername}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AmethystPrimary)
                                Text(formatRelativeTime(c.createdAtMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(c.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Write a private comment…") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("comment_input"),
                )
                Button(
                    onClick = {
                        onAddComment(draft)
                        draft = ""
                    },
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.height(48.dp).testTag("send_comment_button"),
                ) {
                    Text("Send")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
