package app.wary.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.TokenInputParser
import app.wary.data.Resolution
import app.wary.data.net.ApiException
import app.wary.ui.components.EmptyState
import app.wary.ui.components.waryViewModel
import app.wary.ui.nav.Navigator
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class ScanViewModel(private val c: AppContainer) : ViewModel() {
    data class State(val resolving: Boolean = false, val message: String? = null, val lastCode: String? = null)

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val _events = Channel<Resolution>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun onCode(raw: String) {
        if (_state.value.resolving || raw == _state.value.lastCode) return
        val parsed = TokenInputParser.parse(raw)
        if (parsed.isEmpty || (parsed.candidates.isEmpty() && parsed.coingeckoId == null)) {
            _state.value = State(message = "That QR code doesn't contain a Solana token or address.", lastCode = raw)
            return
        }
        viewModelScope.launch {
            _state.value = State(resolving = true, lastCode = raw)
            val result = try {
                c.tokens.resolve(parsed)
            } catch (e: ApiException) {
                Resolution.NotFound(e.userMessage)
            }
            when (result) {
                is Resolution.NotFound -> _state.value = State(message = result.message, lastCode = raw)
                is Resolution.Choices -> _state.value = State(message = "Ambiguous code; search for it on the Check tab.", lastCode = raw)
                else -> {
                    _state.value = State(lastCode = raw)
                    _events.send(result)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(navigator: Navigator) {
    val vm = waryViewModel { ScanViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) decodeImage(context, uri, vm::onCode)
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
        vm.events.collect { result ->
            when (result) {
                is Resolution.Token -> { navigator.back(); navigator.report(result.mint) }
                is Resolution.Wallet -> { navigator.back(); navigator.wallet(result.address) }
                else -> Unit
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scan a token QR") },
                navigationIcon = { IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
                if (hasPermission) {
                    CameraPreview(onCode = vm::onCode)
                    Box(
                        Modifier
                            .size(240.dp)
                            .border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large),
                    )
                } else {
                    EmptyState(
                        Icons.Rounded.QrCodeScanner,
                        "Camera permission needed",
                        "Wary uses the camera only to read QR codes. Nothing is recorded or uploaded.",
                        actionLabel = "Allow camera",
                        onAction = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    )
                }
                if (state.resolving) CircularProgressIndicator()
            }
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    state.message ?: "Point at a QR code with a token address, a Solana Pay link or a token page link.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = if (state.message != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                FilledTonalButton(onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Rounded.Image, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text("Scan a screenshot instead")
                }
            }
        }
    }
}

private val scannerOptions = BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()

private fun decodeImage(context: android.content.Context, uri: Uri, onCode: (String) -> Unit) {
    val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull() ?: return
    val scanner = BarcodeScanning.getClient(scannerOptions)
    scanner.process(image)
        .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let(onCode) ?: onCode("") }
        .addOnCompleteListener { scanner.close() }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraPreview(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient(scannerOptions) }
    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            scanner.close()
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy ->
                    val media = proxy.image
                    if (media == null) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                    scanner.process(input)
                        .addOnSuccessListener { codes ->
                            codes.firstNotNullOfOrNull { it.rawValue }?.let { value ->
                                ContextCompat.getMainExecutor(context).execute { onCode(value) }
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                runCatching {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        },
    )
}
