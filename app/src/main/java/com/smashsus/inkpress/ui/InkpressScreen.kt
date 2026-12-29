package com.smashsus.inkpress.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.smashsus.inkpress.InkpressController
import com.smashsus.inkpress.PressStage
import com.smashsus.inkpress.data.ScribdDoc
import com.smashsus.inkpress.data.ScribdPage
import com.smashsus.inkpress.data.ScribdResolver
import com.smashsus.inkpress.pdf.PaperFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun InkpressScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { InkpressController(context.applicationContext, scope) }

    val webView = remember {
        WebView(context).apply { ScribdResolver.configure(this) }
    }
    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) controller.press()
        else controller.report("Storage permission needed", "Allow storage access to save the PDF into Downloads.")
    }

    val onSave: () -> Unit = {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            controller.press()
        }
    }

    Box(Modifier.fillMaxSize().background(Paper)) {
        // Invisible WebView that reads the Scribd page (JS runs normally there).
        AndroidView(
            factory = { webView },
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = 360.dp, height = 640.dp)
                .alpha(0f)
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 26.dp)
        ) {
            item { Masthead() }
            item { Box(Modifier.fillMaxWidth().height(1.dp).background(Ink)) }
            item { UrlBlock(controller, webView) }
            item { FormatPicker(controller) }
            item { ProgressBlock(controller) }
            item { SaveBlock(controller, onSave) }
            item { ProofSheet(controller) }
            item { Footer() }
        }
    }
}

/* ---------- masthead ---------- */

@Composable
private fun Masthead() {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                BrandMark()
                Text(
                    text = "INKPRESS",
                    fontFamily = Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    letterSpacing = 1.6.sp,
                    color = Ink
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
    }
}

@Composable
private fun BrandMark() {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.5.dp.toPx()
        drawRect(
            color = Ink,
            topLeft = Offset(w * 0.08f, h * 0.08f),
            size = Size(w * 0.54f, h * 0.72f),
            style = Stroke(sw)
        )
        drawRect(
            color = Ink,
            topLeft = Offset(w * 0.34f, h * 0.22f),
            size = Size(w * 0.56f, h * 0.72f)
        )
    }
}

/* ---------- url input ---------- */

@Composable
private fun UrlBlock(controller: InkpressController, webView: WebView) {
    val focus = LocalFocusManager.current
    val shake = remember { Animatable(0f) }
    LaunchedEffect(controller.errorTick) {
        if (controller.errorTick > 0) {
            shake.snapTo(0f)
            shake.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 360
                    -8f at 50
                    7f at 120
                    -5f at 190
                    3f at 260
                    0f at 320
                }
            )
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 22.dp)
            .offset { IntOffset(shake.value.roundToInt(), 0) }
    ) {
        Text(
            text = "DOCUMENT LINK",
            fontFamily = Mono,
            fontSize = 10.sp,
            letterSpacing = 1.5.sp,
            color = Ash,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(Sheet)
                .border(1.dp, Ink)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (controller.url.isEmpty()) {
                Text(
                    text = "https://www.scribd.com/document/…",
                    fontFamily = Mono,
                    fontSize = 13.sp,
                    color = Silver,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = controller.url,
                onValueChange = { controller.url = it },
                enabled = !controller.busy,
                singleLine = true,
                textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp, color = Ink),
                cursorBrush = SolidColor(Ink),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    focus.clearFocus()
                    controller.pull(webView)
                }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(10.dp))
        val pullEnabled = !controller.busy
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .background(if (pullEnabled) Ink else Color.Transparent)
                .border(1.dp, if (pullEnabled) Ink else Silver)
                .clickable(enabled = pullEnabled) {
                    focus.clearFocus()
                    controller.pull(webView)
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (controller.stage == PressStage.RESOLVING) "PULLING…" else "PULL PAGES",
                fontFamily = Mono,
                fontSize = 11.sp,
                letterSpacing = 1.8.sp,
                color = if (pullEnabled) Paper else Ash
            )
        }
    }
}

/* ---------- page format ---------- */

@Composable
private fun FormatPicker(controller: InkpressController) {
    val enabled = !controller.busy
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PaperFormat.entries.forEach { option ->
            val selected = controller.format == option
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .background(if (selected) Ink else Color.Transparent)
                    .border(1.dp, if (selected) Ink else if (enabled) Silver else Fog)
                    .clickable(enabled = enabled) { controller.selectFormat(option) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option.label.uppercase(),
                    fontFamily = Mono,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.2.sp,
                    color = if (selected) Paper else if (enabled) Ink else Ash,
                    maxLines = 1
                )
            }
        }
    }
}

/* ---------- press status + progress ---------- */

@Composable
private fun ProgressBlock(controller: InkpressController) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(controller.errorTick) {
        if (controller.errorTick > 0) {
            shake.snapTo(0f)
            shake.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 380
                    -7f at 50
                    6f at 120
                    -4f at 190
                    3f at 260
                    0f at 330
                }
            )
        }
    }
    val fill by animateFloatAsState(
        targetValue = controller.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "press-fill"
    )

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 22.dp)
            .offset { IntOffset(shake.value.roundToInt(), 0) }
            .background(Ink)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (controller.stage == PressStage.DONE) {
                SuccessCheck(Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
            } else if (controller.isError) {
                Box(
                    Modifier.size(18.dp).background(Paper),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "!",
                        fontFamily = Mono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = Ink
                    )
                }
                Spacer(Modifier.width(9.dp))
            }
            AnimatedContent(
                targetState = controller.statusTitle,
                transitionSpec = {
                    (slideInVertically(tween(220)) { it } + fadeIn(tween(180))) togetherWith
                        (slideOutVertically(tween(170)) { -it } + fadeOut(tween(130)))
                },
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
                label = "status-title"
            ) { title ->
                Text(
                    text = title,
                    fontFamily = Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    color = Paper,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (controller.counter.isNotEmpty()) {
                val parts = controller.counter.split(" / ", limit = 2)
                val current = parts[0]
                val suffix = if (parts.size == 2) " / ${parts[1]}" else ""
                Spacer(Modifier.width(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedContent(
                        targetState = current,
                        transitionSpec = {
                            (slideInVertically(tween(160)) { it / 2 } + fadeIn(tween(140))) togetherWith
                                (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(110)))
                        },
                        label = "status-counter"
                    ) { count ->
                        Text(
                            text = count,
                            fontFamily = Mono,
                            fontSize = 10.5.sp,
                            letterSpacing = 1.2.sp,
                            color = Silver,
                            maxLines = 1
                        )
                    }
                    if (suffix.isNotEmpty()) {
                        Text(
                            text = suffix,
                            fontFamily = Mono,
                            fontSize = 10.5.sp,
                            letterSpacing = 1.2.sp,
                            color = Silver,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ProgressTrack(controller.stage, fill)
        Spacer(Modifier.height(10.dp))
        AnimatedContent(
            targetState = controller.detail,
            transitionSpec = {
                (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 3 }) togetherWith
                    fadeOut(tween(140))
            },
            label = "status-detail"
        ) { line ->
            Text(
                text = line,
                fontFamily = Mono,
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
                color = LogDim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProgressTrack(stage: PressStage, fill: Float) {
    val reading = stage == PressStage.RESOLVING
    val sweep = rememberInfiniteTransition(label = "indeterminate")
    val pos by sweep.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1050, easing = LinearEasing)),
        label = "sweep"
    )
    Canvas(Modifier.fillMaxWidth().height(3.dp)) {
        val w = size.width
        val h = size.height
        drawRect(color = Color(0xFF343434), size = size)
        if (reading) {
            val seg = w * 0.3f
            val x = -seg + pos * (w + seg)
            val left = x.coerceAtLeast(0f)
            val right = (x + seg).coerceAtMost(w)
            if (right > left) {
                drawRect(color = Paper, topLeft = Offset(left, 0f), size = Size(right - left, h))
            }
        } else if (fill > 0f) {
            drawRect(color = Paper, size = Size(w * fill, h))
        }
    }
}

@Composable
private fun SuccessCheck(modifier: Modifier = Modifier) {
    val draw = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        draw.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 950,
                delayMillis = 120,
                easing = FastOutSlowInEasing
            )
        )
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(
            color = Paper,
            radius = w * 0.47f,
            center = Offset(w / 2f, h / 2f),
            style = Stroke(width = 1.4.dp.toPx())
        )
        val a = Offset(w * 0.25f, h * 0.52f)
        val b = Offset(w * 0.43f, h * 0.70f)
        val c = Offset(w * 0.76f, h * 0.33f)
        val p = draw.value
        val sw = 2.1.dp.toPx()
        val p1 = (p / 0.42f).coerceIn(0f, 1f)
        val p2 = ((p - 0.42f) / 0.58f).coerceIn(0f, 1f)
        if (p1 > 0f) {
            drawLine(Paper, a, Offset(a.x + (b.x - a.x) * p1, a.y + (b.y - a.y) * p1), sw, cap = StrokeCap.Square)
        }
        if (p2 > 0f) {
            drawLine(Paper, b, Offset(b.x + (c.x - b.x) * p2, b.y + (c.y - b.y) * p2), sw, cap = StrokeCap.Square)
        }
    }
}

/* ---------- save bar ---------- */

@Composable
private fun SaveBlock(controller: InkpressController, onSave: () -> Unit) {
    val enabled = controller.stage == PressStage.READY || controller.stage == PressStage.DONE
    val label = when (controller.stage) {
        PressStage.PRESSING -> "Pressing…"
        PressStage.DONE -> "Saved"
        else -> "Save PDF"
    }
    val meta = controller.formatMeta

    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .background(if (enabled) Ink else Color.Transparent)
                .border(1.dp, if (enabled) Ink else Silver)
                .clickable(enabled = enabled) { onSave() }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                AnimatedContent(
                    targetState = label,
                    transitionSpec = {
                        (slideInVertically(tween(220)) { it } + fadeIn(tween(180))) togetherWith
                            (slideOutVertically(tween(170)) { -it } + fadeOut(tween(130)))
                    },
                    label = "save-label"
                ) { text ->
                    Text(
                        text = text,
                        fontFamily = Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        color = if (enabled) Paper else Silver
                    )
                }
                Text(
                    text = meta,
                    fontFamily = Mono,
                    fontSize = 10.sp,
                    letterSpacing = 1.3.sp,
                    color = Silver
                )
            }
        }
        if (controller.savedUri != null) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Open PDF") { controller.openPdf() }
                GhostButton("Share") { controller.sharePdf() }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = controller.savedLocation,
                fontFamily = Mono,
                fontSize = 9.5.sp,
                color = Ash
            )
        }
    }
}

@Composable
private fun GhostButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .border(1.dp, Ink)
            .clickable { onClick() }
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            fontFamily = Mono,
            fontSize = 9.5.sp,
            letterSpacing = 1.3.sp,
            color = Ink
        )
    }
}

/* ---------- proof sheet ---------- */

@Composable
private fun ProofSheet(controller: InkpressController) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
            .drawBehind { drawCropMarks() }
            .padding(10.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(Sheet)
                .border(1.dp, Ink)
                .padding(16.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
                when (controller.stage) {
                    PressStage.IDLE -> EmptyProof()
                    PressStage.RESOLVING -> LoadingProof()
                    else -> {
                        val currentDoc = controller.doc
                        if (currentDoc != null) ReadyProof(controller, currentDoc) else EmptyProof()
                    }
                }
            }

            AnimatedVisibility(
                visible = controller.stage == PressStage.DONE,
                enter = fadeIn(tween(180)) + scaleIn(
                    initialScale = 1.35f,
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-18).dp)
            ) {
                Stamp(controller.doc?.pages?.size ?: 0)
            }
        }
    }
}

private fun DrawScope.drawCropMarks() {
    val inset = 1.dp.toPx()
    val len = 8.dp.toPx()
    val sw = 1.dp.toPx()
    val w = size.width
    val h = size.height
    drawLine(Ink, Offset(inset, inset), Offset(inset + len, inset), sw)
    drawLine(Ink, Offset(inset, inset), Offset(inset, inset + len), sw)
    drawLine(Ink, Offset(w - inset, inset), Offset(w - inset - len, inset), sw)
    drawLine(Ink, Offset(w - inset, inset), Offset(w - inset, inset + len), sw)
    drawLine(Ink, Offset(inset, h - inset), Offset(inset + len, h - inset), sw)
    drawLine(Ink, Offset(inset, h - inset), Offset(inset, h - inset - len), sw)
    drawLine(Ink, Offset(w - inset, h - inset), Offset(w - inset - len, h - inset), sw)
    drawLine(Ink, Offset(w - inset, h - inset), Offset(w - inset, h - inset - len), sw)
}

@Composable
private fun EmptyProof() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostPage(Modifier.size(40.dp, 54.dp))
            GhostPage(Modifier.size(40.dp, 54.dp).offset(y = (-7).dp))
            GhostPage(Modifier.size(40.dp, 54.dp).offset(y = 4.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = "Nothing on the press yet.",
            fontFamily = Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Paste a Scribd document link and Inkpress will lay out every page here.",
            fontFamily = Mono,
            fontSize = 11.sp,
            lineHeight = 18.sp,
            color = Ash,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
private fun GhostPage(modifier: Modifier) {
    Box(modifier.background(Sheet).border(1.dp, Silver))
}

@Composable
private fun LoadingProof() {
    val blink by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "loading-alpha"
    )
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth(0.6f).height(22.dp).background(Fog.copy(alpha = blink)))
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth(0.36f).height(11.dp).background(Fog.copy(alpha = blink)))
        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Fog))
        Spacer(Modifier.height(16.dp))
        for (row in 0 until 3) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (col in 0 until 3) {
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(0.75f)
                            .background(Fog.copy(alpha = blink))
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ReadyProof(controller: InkpressController, doc: ScribdDoc) {
    val pop = remember { Animatable(1f) }
    LaunchedEffect(controller.resolvedTick) {
        if (controller.resolvedTick > 0) {
            pop.snapTo(1.28f)
            pop.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = doc.title,
                    fontFamily = Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                    lineHeight = 24.sp,
                    color = Ink
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${doc.pages.size} pages  |  A4 proof  |  doc ${doc.doc}",
                    fontFamily = Mono,
                    fontSize = 9.5.sp,
                    lineHeight = 14.sp,
                    color = Ash
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${doc.pages.size}",
                    fontFamily = Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 50.sp,
                    lineHeight = 50.sp,
                    color = Ink,
                    modifier = Modifier.graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }
                )
                Text(
                    text = "PAGES",
                    fontFamily = Mono,
                    fontSize = 9.sp,
                    letterSpacing = 1.6.sp,
                    color = Ash
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxWidth().height(430.dp).clipToBounds(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 4.dp)
        ) {
            items(doc.pages, key = { it.n }) { page ->
                PageThumb(page, doc, controller)
            }
        }
    }
}

@Composable
private fun PageThumb(page: ScribdPage, doc: ScribdDoc, controller: InkpressController) {
    var bitmap by remember(doc.doc, page.n) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(doc.doc, page.n) { mutableStateOf(false) }
    val blink by rememberInfiniteTransition(label = "thumb").animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "thumb-alpha"
    )

    LaunchedEffect(doc.doc, page.n) {
        try {
            val file = controller.loadPage(page)
            if (file != null) {
                val bmp = withContext(Dispatchers.IO) {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                }
                if (bmp != null) bitmap = bmp.asImageBitmap() else failed = true
            } else {
                failed = true
            }
        } catch (e: Exception) {
            failed = true
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .background(Fog),
            contentAlignment = Alignment.Center
        ) {
            val img = bitmap
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = "Page ${page.n}",
                    contentScale = ContentScale.Crop,
                    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
                    modifier = Modifier.fillMaxSize()
                )
            } else if (failed) {
                Text(text = "no page", fontFamily = Mono, fontSize = 9.sp, color = Ash)
            } else {
                Box(Modifier.fillMaxSize().background(Fog.copy(alpha = blink)))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = "%02d".format(page.n),
            fontFamily = Mono,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            color = Ash
        )
    }
}

@Composable
private fun Stamp(pages: Int) {
    Box(
        Modifier
            .rotate(-7f)
            .background(White.copy(alpha = 0.94f))
            .padding(4.dp)
            .border(2.dp, Ink)
            .padding(2.dp)
            .border(1.dp, Ink)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "PRESSED",
                fontFamily = Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = 2.4.sp,
                color = Ink
            )
            Text(
                text = "$pages PP / A4",
                fontFamily = Mono,
                fontSize = 8.sp,
                letterSpacing = 1.2.sp,
                color = Graphite
            )
        }
    }
}

/* ---------- footer ---------- */

@Composable
private fun Footer() {
    Column(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Runs on-device. Nothing is uploaded.",
            fontFamily = Mono,
            fontSize = 9.sp,
            color = Ash
        )
        Text(
            text = "github.com/smassus/inkpress",
            fontFamily = Mono,
            fontSize = 9.sp,
            color = Ink,
            textDecoration = TextDecoration.Underline
        )
    }
}
