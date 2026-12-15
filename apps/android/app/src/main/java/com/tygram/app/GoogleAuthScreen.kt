package com.tygram.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.tygram.app.data.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import android.util.Base64

data class GoogleAuthResult(
    val userId: String,
    val email: String,
    val displayName: String,
    val avatarUrl: String,
    val supabaseAccessToken: String? = null
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun generateNonce(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}

@Composable
fun GoogleSignInScreen(
    onSignedIn: (GoogleAuthResult) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val buttonScale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "google_btn_scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .systemBarsPadding()
            .padding(horizontal = 28.dp)
    ) {
        // Brand Identity Center-Top
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-64).dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "TyGram",
                color = Color.White,
                fontSize = 38.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1.0).sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Fast conversations, polls & threads.",
                color = Color(0xFF71767B),
                fontSize = 15.sp
            )
        }

        // Bottom Rounded Native Google Sign-In Button ONLY
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (errorMessage != null) {
                Text(
                    text = errorMessage!!,
                    color = Color(0xFFF4212E),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            Button(
                onClick = {
                    if (isLoading) return@Button
                    val activity = context.findActivity() ?: return@Button
                    scope.launch {
                        isLoading = true
                        errorMessage = null
                        val result = launchNativeGoogleAccountSelector(activity)
                        isLoading = false
                        result.onSuccess { authData ->
                            onSignedIn(authData)
                        }.onFailure { err ->
                            if (err !is GetCredentialCancellationException) {
                                errorMessage = err.message ?: "Google Sign-In failed. Check Google Play Services."
                            }
                        }
                    }
                },
                enabled = !isLoading,
                interactionSource = interactionSource,
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    disabledContainerColor = Color(0xFFE5E7EB)
                ),
                border = BorderStroke(1.dp, Color(0xFFDADCE0)),
                contentPadding = PaddingValues(horizontal = 24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .graphicsLayer {
                        scaleX = buttonScale
                        scaleY = buttonScale
                    }
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = Color(0xFF1F1F1F),
                        strokeWidth = 2.2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_google_g),
                            contentDescription = "Google Logo",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Continue with Google",
                            color = Color(0xFF1F1F1F),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.1.sp
                        )
                    }
                }
            }
        }
    }
}

private suspend fun launchNativeGoogleAccountSelector(activity: Activity): Result<GoogleAuthResult> {
    return runCatching {
        val credentialManager = CredentialManager.create(activity)
        val serverClientId = SupabaseConfig.GOOGLE_WEB_CLIENT_ID.ifBlank {
            "googleusercontent.com"
        }

        // Triggers the native OS Google Account Selector Bottom Sheet
        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId)
            .setNonce(generateNonce())
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        val response = credentialManager.getCredential(
            context = activity,
            request = request
        )

        val credential = response.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val idToken = googleCred.idToken
            val email = googleCred.id
            val displayName = googleCred.displayName ?: email.substringBefore("@")
            val avatarUrl = googleCred.profilePictureUri?.toString() ?: ""

            // Exchange Google ID Token with Supabase Auth using GitHub Secrets (SUPABASE_URL & SUPABASE_PUBLISHABLE_KEY)
            var supabaseToken: String? = null
            var resolvedUserId = "google_${email.hashCode()}"

            if (SupabaseConfig.isLiveConnected) {
                val exchange = exchangeGoogleTokenWithSupabase(idToken)
                if (exchange != null) {
                    supabaseToken = exchange.first
                    resolvedUserId = exchange.second
                }
            }

            GoogleAuthResult(
                userId = resolvedUserId,
                email = email,
                displayName = displayName,
                avatarUrl = avatarUrl,
                supabaseAccessToken = supabaseToken
            )
        } else {
            throw IllegalStateException("Unexpected credential type returned")
        }
    }
}

private suspend fun exchangeGoogleTokenWithSupabase(idToken: String): Pair<String, String>? {
    return withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = SupabaseConfig.SUPABASE_URL.trimEnd('/')
            val endpoint = URL("$baseUrl/auth/v1/token?grant_type=id_token")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("apikey", SupabaseConfig.SUPABASE_PUBLISHABLE_KEY)
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
            }
            val payload = JSONObject().apply {
                put("provider", "google")
                put("id_token", idToken)
            }.toString()

            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            if (conn.responseCode in 200..299) {
                val resp = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(resp)
                val accessToken = json.optString("access_token")
                val userId = json.optJSONObject("user")?.optString("id") ?: ""
                if (accessToken.isNotBlank() && userId.isNotBlank()) {
                    Pair(accessToken, userId)
                } else null
            } else null
        }.getOrNull()
    }
}
