package ai.snapkitty.ocr

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.snapkitty.ocr.ocr.OcrProcessor
import ai.snapkitty.ocr.agent.AgentBridge
import ai.snapkitty.ocr.ui.theme.SnapKittyOcrTheme

class MainActivity : ComponentActivity() {

    private val ocrProcessor by lazy { OcrProcessor(this) }
    private val agentBridge  by lazy { AgentBridge() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SnapKittyOcrTheme {
                OcrScreen(ocrProcessor, agentBridge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrScreen(
    ocrProcessor: OcrProcessor,
    agentBridge: AgentBridge
) {
    var results    by remember { mutableStateOf<List<OcrResult>>(emptyList()) }
    var processing by remember { mutableStateOf(false) }
    var status     by remember { mutableStateOf("Ready — pick images or tap camera") }
    var chapterTag by remember { mutableStateOf("THE_BOOK") }

    // Multi-image picker
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        processing = true
        status = "Processing ${uris.size} pages…"
        ocrProcessor.processImages(uris, chapterTag) { result ->
            results = results + result
            status = "Done: ${results.size} pages sealed ⬡"
            processing = false
            // Push to agents in background
            agentBridge.pushOcrResult(result)
        }
    }

    // Camera launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        bitmap ?: return@rememberLauncherForActivityResult
        processing = true
        status = "Processing camera page…"
        ocrProcessor.processBitmap(bitmap, chapterTag) { result ->
            results = results + result
            status = "Done: ${results.size} pages sealed ⬡"
            processing = false
            agentBridge.pushOcrResult(result)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("⬡ SnapKitty OCR — The Book") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Chapter tag input
            OutlinedTextField(
                value = chapterTag,
                onValueChange = { chapterTag = it },
                label = { Text("Chapter / Section Tag") },
                placeholder = { Text("e.g. THE_BOOK_CH3, MOTHERS_POEM") },
                modifier = Modifier.fillMaxWidth()
            )

            // Action row
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { imagePicker.launch("image/*") },
                    modifier = Modifier.weight(1f),
                    enabled = !processing
                ) {
                    Text("Pick Pages")
                }
                Button(
                    onClick = { cameraLauncher.launch(null) },
                    modifier = Modifier.weight(1f),
                    enabled = !processing
                ) {
                    Text("Camera")
                }
            }

            // Status
            if (processing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )

            Divider()

            // Results
            if (results.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No pages processed yet.\nPick handwritten images or use the camera.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(results) { result ->
                        OcrResultCard(result)
                    }
                }

                // Export all
                Button(
                    onClick = {
                        agentBridge.pushAllResults(results)
                        status = "All ${results.size} pages pushed to agents ⬡ Ω ↺"
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Push All to Agents (${results.size} pages)")
                }
            }
        }
    }
}

@Composable
fun OcrResultCard(result: OcrResult) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = result.tag,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "⬡ ${result.wormHash.take(8)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = result.text.take(300) + if (result.text.length > 300) "…" else "",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${result.wordCount} words · confidence ${result.confidence}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

data class OcrResult(
    val tag:        String,
    val text:       String,
    val wordCount:  Int,
    val confidence: String,
    val wormHash:   String,
    val timestamp:  String,
    val pageIndex:  Int
)
