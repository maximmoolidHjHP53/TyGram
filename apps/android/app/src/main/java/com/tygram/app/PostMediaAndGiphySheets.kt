package com.tygram.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

const val TYGRAM_GIPHY_API_KEY = "RTUwFs8WOiFqRq0K9UBkWS0OlUy3tVza"

@Composable
fun rememberGifImageLoader(): ImageLoader {
    val context = LocalContext.current
    return remember(context) {
        ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .crossfade(true)
            .build()
    }
}

/**
 * Custom Multi-Photo Picker ONLY for Posts (Strict 10-photo limit, photos only)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostMultiPhotoPickerSheet(
    initialSelected: List<String>,
    onDismiss: () -> Unit,
    onConfirmSelection: (List<String>) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedList = remember { mutableStateListOf<String>().apply { addAll(initialSelected.take(10)) } }

    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }

    var galleryUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) {
            permLauncher.launch(permission)
        } else {
            galleryUris = withContext(Dispatchers.IO) { queryPostGalleryPhotos(context) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(min = 420.dp, max = 600.dp).padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cancel", color = Color(0xFF71767B), modifier = Modifier.clickable { onDismiss() })
                Text("Photos (${selectedList.size}/10)", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = {
                        onConfirmSelection(selectedList.toList())
                        onDismiss()
                    },
                    enabled = selectedList.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        disabledContainerColor = Color(0xFF2C2F36)
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = "Add (${selectedList.size})",
                        color = if (selectedList.isNotEmpty()) Color.Black else Color(0xFF71767B),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF26292E))
            Spacer(modifier = Modifier.height(10.dp))

            if (!hasPermission) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Allow photo access to select up to 10 photos", color = Color(0xFF71767B))
                    Button(
                        onClick = { permLauncher.launch(permission) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text("Allow Photos", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                ) {
                    items(galleryUris, key = { it.toString() }) { uri ->
                        val uriStr = uri.toString()
                        val selectedIndex = selectedList.indexOf(uriStr)
                        val isSelected = selectedIndex != -1
                        val thumb = loadSampledBitmap(uriStr, reqSizePx = 220)

                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF1C1E22))
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) Color(0xFF1D9BF0) else Color(0xFF2A2D34),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    if (isSelected) {
                                        selectedList.remove(uriStr)
                                    } else if (selectedList.size < 10) {
                                        selectedList.add(uriStr)
                                    }
                                }
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = "Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            // Numbered Selection Badge (1..10)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) Color(0xFF1D9BF0) else Color(0x88000000))
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Text(
                                        text = "${selectedIndex + 1}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun queryPostGalleryPhotos(context: Context): List<Uri> {
    val result = mutableListOf<Uri>()
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
    context.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection,
        null,
        null,
        sortOrder
    )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        var count = 0
        while (cursor.moveToNext() && count < 90) {
            val id = cursor.getLong(idCol)
            result.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))
            count++
        }
    }
    return result
}

data class GiphyItem(
    val id: String,
    val previewUrl: String,
    val fullUrl: String
)

/**
 * GIPHY Sheet Selector ONLY for Comments
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GiphyCommentPickerSheet(
    onDismiss: () -> Unit,
    onGifSelected: (String) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val gifLoader = rememberGifImageLoader()
    val isOnline = remember { isNetworkAvailable(context) }
    var searchQuery by remember { mutableStateOf("") }
    var gifs by remember { mutableStateOf<List<GiphyItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(searchQuery) {
        isLoading = true
        if (searchQuery.isNotBlank()) delay(280)
        gifs = withContext(Dispatchers.IO) { fetchGiphyGifs(searchQuery) }
        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(min = 420.dp, max = 580.dp).padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cancel", color = Color(0xFF71767B), modifier = Modifier.clickable { onDismiss() })
                Text("Choose a GIF", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text("GIPHY", color = Color(0xFF38BDF8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search GIPHY...", color = Color(0xFF71767B)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color(0xFF1C1E22),
                    unfocusedContainerColor = Color(0xFF1C1E22),
                    focusedBorderColor = Color(0xFF38BDF8),
                    unfocusedBorderColor = Color(0xFF2B2F36)
                ),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            )

            if (isLoading) {
                Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                }
            } else if (gifs.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    Text(if (!isOnline) "Device is offline — turn on Wi-Fi or mobile data" else "No GIFs matched your search", color = Color(0xFF71767B))
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                ) {
                    items(gifs, key = { it.id }) { item ->
                        AsyncImage(
                            model = item.previewUrl,
                            imageLoader = gifLoader,
                            contentDescription = "GIF",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF1C1E22))
                                .clickable {
                                    onGifSelected(item.fullUrl)
                                    onDismiss()
                                }
                        )
                    }
                }
            }
        }
    }
}

private fun isNetworkAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private fun fetchGiphyGifs(query: String): List<GiphyItem> {
    return runCatching {
        val endpoint = if (query.isBlank()) {
            "https://api.giphy.com/v1/gifs/trending?api_key=$TYGRAM_GIPHY_API_KEY&limit=24&rating=pg-13"
        } else {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            "https://api.giphy.com/v1/gifs/search?api_key=$TYGRAM_GIPHY_API_KEY&q=$encoded&limit=24&rating=pg-13"
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "TyGram-Android/1.0")
            connectTimeout = 8000
            readTimeout = 8000
        }
        if (conn.responseCode !in 200..299) return@runCatching emptyList()
        val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
        val dataArr = JSONObject(jsonStr).getJSONArray("data")
        val list = mutableListOf<GiphyItem>()
        for (i in 0 until dataArr.length()) {
            val obj = dataArr.getJSONObject(i)
            val id = obj.getString("id")
            val images = obj.getJSONObject("images")
            val fixedWidth = images.optJSONObject("fixed_width") ?: images.getJSONObject("original")
            val url = fixedWidth.getString("url")
            list.add(GiphyItem(id = id, previewUrl = url, fullUrl = url))
        }
        list
    }.getOrDefault(emptyList())
}
