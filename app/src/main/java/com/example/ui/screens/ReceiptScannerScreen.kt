package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.ml.displayConfidence
import com.example.ml.ParsedReceipt
import com.example.ml.ReceiptOcrParser
import com.example.ml.SampleReceiptPreset
import com.example.viewmodel.ExpenseViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun ReceiptScannerScreen(
    viewModel: ExpenseViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedPreset by remember { mutableStateOf(ReceiptOcrParser.SAMPLE_PRESETS.first()) }
    var activeBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var parsedReceipt by remember { mutableStateOf<ParsedReceipt?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var saveSuccessMessage by remember { mutableStateOf<String?>(null) }
    var showRawText by remember { mutableStateOf(false) }
    var scanErrorMessage by remember { mutableStateOf<String?>(null) }

    // Visual Media Picker (Zero-permission photo picker)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isScanning = true
                saveSuccessMessage = null
                scanErrorMessage = null
                val result = viewModel.receiptOcrParser.parseImageUri(context, uri)
                parsedReceipt = result
                if (result == null) {
                    scanErrorMessage = "That photo could not be read. Try again with more light, or add the expense by hand."
                }
                isScanning = false
            }
        }
    }

    // Camera capture: the camera app writes into a temp file in our cache directory, which is
    // handed over as a content Uri through the FileProvider declared in the manifest.
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    var cameraMessage by remember { mutableStateOf<String?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        val uri = pendingCaptureUri
        val file = pendingCaptureFile
        pendingCaptureUri = null
        pendingCaptureFile = null
        if (captured && uri != null) {
            scope.launch {
                isScanning = true
                saveSuccessMessage = null
                scanErrorMessage = null
                try {
                    // Same extraction as a picked photo, so the review step below is identical.
                    val result = viewModel.receiptOcrParser.parseImageUri(context, uri)
                    parsedReceipt = result
                    if (result == null) {
                        scanErrorMessage = "That photo could not be read. Try again with more light, or add the expense by hand."
                    }
                } finally {
                    // The capture has been read into memory by now; drop the temp file either way.
                    deleteReceiptCapture(file)
                    isScanning = false
                }
            }
        } else {
            // Cancelled, or the camera app failed to write: remove the empty file it left behind.
            deleteReceiptCapture(file)
        }
    }

    val startCameraCapture: () -> Unit = {
        val file = newReceiptCaptureFile(context)
        if (file == null) {
            cameraMessage = "The camera could not be started. Try Choose Photo instead."
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCaptureFile = file
            pendingCaptureUri = uri
            cameraMessage = null
            cameraLauncher.launch(uri)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCameraCapture()
        } else {
            cameraMessage = "Camera permission was denied. Allow it in Settings, or use Choose Photo."
        }
    }

    // Initialize with first sample preset on start
    LaunchedEffect(Unit) {
        if (parsedReceipt == null) {
            val bmp = viewModel.receiptOcrParser.createSampleReceiptBitmap(selectedPreset)
            activeBitmap = bmp
            parsedReceipt = viewModel.receiptOcrParser.parseExtractedText(selectedPreset.rawText)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Screen Header
        item {
            Column {
                Text(
                    text = "Receipt OCR Scanner",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Optical Character Recognition & Auto-Expense Extraction",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // Photo Picker & Scan Action Bar
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.DocumentScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Scan Any Receipt",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Select photo or test sample receipts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(imageVector = Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Choose Photo")
                        }

                        OutlinedButton(
                            onClick = {
                                cameraMessage = null
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    startCameraCapture()
                                } else {
                                    // Asked at the point of use, the first time he taps Scan.
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(imageVector = Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Receipt")
                        }
                    }

                    val cameraNotice = cameraMessage
                    if (cameraNotice != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = cameraNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Sample Receipt Presets
        item {
            Text(
                text = "Test Sample Receipts (Emulator Ready)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReceiptOcrParser.SAMPLE_PRESETS.forEach { preset ->
                    val isSelected = selectedPreset.id == preset.id
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedPreset = preset
                            saveSuccessMessage = null
                            scope.launch {
                                isScanning = true
                                val bmp = viewModel.receiptOcrParser.createSampleReceiptBitmap(preset)
                                activeBitmap = bmp
                                parsedReceipt = viewModel.receiptOcrParser.parseExtractedText(preset.rawText)
                                isScanning = false
                            }
                        },
                        label = { Text(preset.title) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Receipt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }

        // Receipt Image Preview
        val bmp = activeBitmap
        if (bmp != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Receipt Document Preview",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isScanning) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("OCR Processing...", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        val scanError = scanErrorMessage
                        if (scanError != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = scanError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Scanned Receipt",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        // Extracted Structured Data Card
        val receipt = parsedReceipt
        if (receipt != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = receipt.merchant,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(receipt.date),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }

                            Text(
                                text = "₹${String.format(Locale.US, "%.2f", receipt.totalAmount)}",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Naive Bayes Auto-Classification Result
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = receipt.predictedCategory.color.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = receipt.predictedCategory.icon,
                                    contentDescription = null,
                                    tint = receipt.predictedCategory.color,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Auto-Classified: ${receipt.predictedCategory.displayName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Naive Bayes Confidence: ${(displayConfidence(receipt.confidence) * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = receipt.predictedCategory.color
                                    )
                                }
                            }
                        }

                        // Extracted Line Items
                        if (receipt.lineItems.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Extracted Line Items (${receipt.lineItems.size}):",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                receipt.lineItems.forEach { item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(text = item.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                        Text(
                                            text = "₹${String.format(Locale.US, "%.2f", item.price)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Save to Expense Ledger Button
                        Button(
                            onClick = {
                                viewModel.recordParsedReceiptAsExpense(receipt)
                                saveSuccessMessage = "Receipt added to Expense Ledger!"
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save to Expense Ledger", fontWeight = FontWeight.Bold)
                        }

                        if (saveSuccessMessage != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = saveSuccessMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF16A34A),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Toggle Raw OCR Text
                        TextButton(
                            onClick = { showRawText = !showRawText },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(if (showRawText) "Hide Raw OCR Text" else "View Raw OCR Text")
                        }

                        if (showRawText) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = receipt.rawOcrText,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Creates an empty file in the app's cache directory for the camera app to write a capture into.
 * Returns null when the directory cannot be made, so the caller can show a message instead of
 * crashing.
 */
private fun newReceiptCaptureFile(context: Context): File? {
    return try {
        val directory = File(context.cacheDir, "receipt-captures")
        if (!directory.exists() && !directory.mkdirs()) return null
        File.createTempFile("receipt-", ".jpg", directory)
    } catch (_: IOException) {
        null
    }
}

/** Deletes a capture once it has been read, so temp photos do not pile up in the cache. */
private fun deleteReceiptCapture(file: File?) {
    if (file != null && file.exists()) {
        file.delete()
    }
}
