package com.zlo.mobile.feature.connect

import com.zlo.mobile.core.ui.kit.*
import android.Manifest
import android.content.pm.PackageManager
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zlo.mobile.core.ui.theme.ZloTheme

/**
 * Camera preview that decodes the first QR code it sees (ZXing on the Y plane) and
 * hands its text to [onResult]. Asks for the camera permission on first show.
 */
@Composable
internal fun QrScannerPanel(
    onResult: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.CAMERA)
    }

    val colors = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val accent = ZloTheme.colors.textPrimary
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, colors.hairline, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                granted -> {
                    CameraQrPreview(
                        onResult = { scanned ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onResult(scanned)
                        },
                    )
                    // Subtle viewfinder corner guides for quick aiming.
                    Canvas(modifier = Modifier.fillMaxSize().padding(32.dp)) {
                        val stroke = 3.5.dp.toPx()
                        val arm = 26.dp.toPx()
                        val w = size.width
                        val h = size.height
                        listOf(
                            Offset(0f, arm) to Offset(0f, 0f),
                            Offset(0f, 0f) to Offset(arm, 0f),
                            Offset(w - arm, 0f) to Offset(w, 0f),
                            Offset(w, 0f) to Offset(w, arm),
                            Offset(0f, h - arm) to Offset(0f, h),
                            Offset(0f, h) to Offset(arm, h),
                            Offset(w - arm, h) to Offset(w, h),
                            Offset(w, h) to Offset(w, h - arm),
                        ).forEach { (start, end) ->
                            drawLine(accent, start, end, strokeWidth = stroke, cap = StrokeCap.Round)
                        }
                    }
                }
                denied -> Text(
                    "Camera access is off. Allow it in Settings, or enter the address instead.",
                    style = ZloTheme.type.bodyMedium,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
                else -> Text("Waiting for camera permission…", color = colors.textSecondary)
            }
        }
        Column(
            modifier = Modifier.padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Point at the QR code in ZLO → Settings → Computers.",
                style = ZloTheme.type.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
private fun CameraQrPreview(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onResult)
    val owner = LocalLifecycleOwner.current
    val view = remember { TextureView(context) }
    // The camera is let go of when the app is left, and taken up again when it is back.
    DisposableEffect(owner, view) {
        val camera = QrCamera(context, view) { latest(it) }
        val watch = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) camera.start() else if (event == Lifecycle.Event.ON_STOP) camera.stop()
        }
        owner.lifecycle.addObserver(watch)
        onDispose {
            owner.lifecycle.removeObserver(watch)
            camera.stop()
        }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
}
