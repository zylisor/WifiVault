package com.wifivault.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Profile: name, photo (or the first letter of the name), how many networks are in the vault,
 * Edit name and photo, and Back up my vault (opens Copy All to Note: the .txt / .csv backup).
 */
@Composable
fun ProfileScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val records by vm.records.collectAsState()
    val name by vm.profileName.collectAsState()
    val photo by vm.profilePhoto.collectAsState()
    var editing by remember { mutableStateOf(false) }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: Exception) {
                // The picker gave no lasting permission; the photo is still shown until the app restarts.
            }
            vm.setProfilePhoto(uri.toString())
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Profile") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .border(3.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape)
                        .padding(5.dp)
                ) {
                    ProfileAvatar(
                        name = name,
                        photoUri = photo,
                        size = 96.dp,
                        textStyle = MaterialTheme.typography.headlineLarge
                    )
                }
                Text(name, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Stored only on this phone",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Saved networks", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "In your vault",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "${records.size}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            SettingRow(
                title = "Edit name and photo",
                subtitle = "Change how your profile looks"
            ) { editing = true }

            SettingRow(
                title = "Back up my vault",
                subtitle = "Save a .txt or .csv file"
            ) { vm.screen = Screen.CopyAll }
        }
    }

    if (editing) {
        var draft by remember(name) { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Edit name and photo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "The name of your phone is used until you type your own name here. " +
                            "Photo: pick any picture from your phone. Without a photo, the first " +
                            "letter of your name is shown.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { photoLauncher.launch(arrayOf("image/*")) }) {
                            Text(if (photo.isEmpty()) "Choose photo" else "Change photo")
                        }
                        if (photo.isNotEmpty()) {
                            TextButton(onClick = { vm.setProfilePhoto("") }) { Text("Remove photo") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setProfileName(draft)
                    editing = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text("Cancel") }
            }
        )
    }
}

/** A round avatar: the chosen profile photo, or the first letter of [name] when there is none. */
@Composable
fun ProfileAvatar(
    name: String,
    photoUri: String,
    size: Dp,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium
) {
    val context = LocalContext.current
    // The photo is decoded in the background, so a big picture never makes the screen stutter.
    val bitmap by produceState<ImageBitmap?>(initialValue = null, photoUri) {
        value = if (photoUri.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) { decodeAvatar(context.applicationContext, Uri.parse(photoUri)) }
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        val avatar = bitmap
        if (avatar != null) {
            Image(
                bitmap = avatar,
                contentDescription = "Profile photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initialOf(name),
                style = textStyle,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

private fun initialOf(name: String): String {
    val t = name.trim()
    return if (t.isEmpty()) "?" else t.substring(0, 1).uppercase(Locale.getDefault())
}

/** Loads the profile photo small (about 256 px), so a big picture does not use much memory. */
private fun decodeAvatar(context: Context, uri: Uri): ImageBitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        null
    } else {
        var sample = 1
        while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)?.asImageBitmap()
        }
    }
} catch (e: Exception) {
    null
}
