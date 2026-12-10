package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.bi
import com.example.ui.theme.BrightAzure
import com.example.ui.theme.DeepNavySidebar
import com.example.ui.theme.RoyalCobalt

@Composable
fun AuthScreen(
    prefs: AppPreferencesState,
    authBusy: Boolean,
    lang: AppLanguage,
    onLogin: (String, String) -> Unit,
    onSignUp: (String, String, String, String) -> Unit,
    onPasswordRecovery: (String) -> Unit,
    onSaveAppwriteConfig: (String, String, String, String) -> Unit,
    onToggleLanguage: (String) -> Unit
) {
    var mode by remember { mutableStateOf("LOGIN") } // LOGIN, SIGNUP, RECOVERY
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(DeepNavySidebar, RoyalCobalt, MaterialTheme.colorScheme.background)
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = true,
                    onClick = { onToggleLanguage(if (lang == AppLanguage.EN) "hi" else "en") },
                    label = { Text(if (lang == AppLanguage.EN) "English / हिन्दी" else "हिन्दी / English") },
                    leadingIcon = { Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color.White.copy(alpha = 0.16f),
                        selectedLabelColor = Color.White,
                        selectedLeadingIconColor = Color.White
                    )
                )
                TextButton(
                    onClick = { showServerDialog = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                ) {
                    Icon(Icons.Default.CloudQueue, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (prefs.appwriteProjectId.isBlank()) bi(lang, "Appwrite Setup", "Appwrite सेटअप")
                        else bi(lang, "Cloud Connected", "क्लाउड सेट")
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Image(
                painter = painterResource(id = R.drawable.mg_travels_logo),
                contentDescription = "MG TRAVELS Logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "MG TRAVELS",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Text(
                bi(lang, "Car Booking & Fleet Management", "कार बुकिंग और फ्लीट प्रबंधन"),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f)
            )

            Spacer(Modifier.height(22.dp))

            ElevatedCard(
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val tabs = listOf(
                            "LOGIN" to bi(lang, "Login", "लॉगिन"),
                            "SIGNUP" to bi(lang, "Create Account", "नया खाता"),
                            "RECOVERY" to bi(lang, "Recover", "रिकवरी")
                        )
                        tabs.forEach { (key, title) ->
                            FilterChip(
                                selected = mode == key,
                                onClick = { mode = key },
                                label = { Text(title, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (mode == "SIGNUP") {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text(bi(lang, "Business / Full Name", "पूरा नाम / व्यवसाय")) },
                            leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("signup_name_input")
                        )
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text(bi(lang, "Username", "यूज़रनेम")) },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("signup_username_input")
                        )
                    }

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = {
                            Text(
                                if (mode == "LOGIN") bi(lang, "Username or Email", "यूज़रनेम या ईमेल")
                                else bi(lang, "Email Address", "ईमेल पता")
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("auth_email_input")
                    )

                    if (mode != "RECOVERY") {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(bi(lang, "Password", "पासवर्ड")) },
                            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle password"
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("auth_password_input")
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = BrightAzure)
                            Text(
                                bi(
                                    lang,
                                    "One-time login per device. Sessions persist securely via Android Keystore and sync across all your devices via Appwrite.",
                                    "प्रति डिवाइस एक बार लॉगिन। सत्र Android Keystore द्वारा सुरक्षित रहते हैं और Appwrite से सभी डिवाइस पर सिंक होते हैं।"
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Button(
                        onClick = {
                            when (mode) {
                                "LOGIN" -> onLogin(email, password)
                                "SIGNUP" -> onSignUp(username, email, password, displayName)
                                "RECOVERY" -> onPasswordRecovery(email)
                            }
                        },
                        enabled = !authBusy && email.isNotBlank() && (mode == "RECOVERY" || password.length >= 6),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("auth_submit_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (authBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            when (mode) {
                                "LOGIN" -> bi(lang, "Sign In to MG TRAVELS", "MG TRAVELS में साइन इन करें")
                                "SIGNUP" -> bi(lang, "Create Account & Continue", "खाता बनाएं और आगे बढ़ें")
                                else -> bi(lang, "Send Recovery Email", "रिकवरी ईमेल भेजें")
                            }
                        )
                    }
                }
            }
        }
    }

    if (showServerDialog) {
        AppwriteServerDialog(
            currentEndpoint = prefs.appwriteEndpoint,
            currentProjectId = prefs.appwriteProjectId,
            currentDbId = prefs.appwriteDatabaseId,
            currentBucketId = prefs.appwriteBucketId,
            onDismiss = { showServerDialog = false },
            onSave = { ep, pid, db, bucket ->
                onSaveAppwriteConfig(ep, pid, db, bucket)
                showServerDialog = false
            }
        )
    }
}

@Composable
fun AppwriteServerDialog(
    currentEndpoint: String,
    currentProjectId: String,
    currentDbId: String,
    currentBucketId: String = "mg_travels_excel_backups",
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    var endpoint by remember { mutableStateOf(currentEndpoint) }
    var projectId by remember { mutableStateOf(currentProjectId) }
    var databaseId by remember { mutableStateOf(currentDbId) }
    var bucketId by remember { mutableStateOf(currentBucketId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Appwrite Cloud Backend") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Connect your Appwrite Cloud or self-hosted project for multi-device authentication, database sync, and Storage Excel backups.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("Appwrite Endpoint") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = projectId,
                    onValueChange = { projectId = it },
                    label = { Text("Project ID") },
                    placeholder = { Text("Leave blank for offline-first vault") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = databaseId,
                    onValueChange = { databaseId = it },
                    label = { Text("Database ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bucketId,
                    onValueChange = { bucketId = it },
                    label = { Text("Storage Bucket ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(endpoint, projectId, databaseId, bucketId) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
