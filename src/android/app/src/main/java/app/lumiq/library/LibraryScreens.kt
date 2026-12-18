package app.lumiq.library

import android.graphics.Bitmap
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiq.AppState
import app.lumiq.ui.Glyph
import app.lumiq.ui.GlyphIcon
import app.lumiq.ui.DialogText
import app.lumiq.ui.LumiqDialog
import app.lumiq.ui.Palette
import app.lumiq.ui.SheetHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun LibraryScreen(app: AppState, onClose: () -> Unit, onOpen: (File) -> Unit) {
    val photos = app.store.photos
    Column(Modifier.fillMaxSize().background(Palette.ink)) {
        SheetHeader("Library", onClose)
        if (photos.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                GlyphIcon(Glyph.Photo, Palette.muted, 40.dp)
                Text("No photos yet", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                Text("Photos you take with Lumiq appear here.", color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 2.dp, end = 2.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.navigationBarsPadding(),
            ) {
                items(photos, key = { it.path }) { file ->
                    Thumbnail(app, file, Modifier.aspectRatio(1f).clickable { onOpen(file) })
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(app: AppState, file: File, modifier: Modifier) {
    var bitmap by remember(file, file.lastModified()) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file, file.lastModified()) { bitmap = withContext(Dispatchers.IO) { app.store.thumbnail(file) } }
    Box(modifier.background(Palette.panel)) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoViewerScreen(app: AppState, start: File, onClose: () -> Unit, onEdit: (File) -> Unit) {
    val context = LocalContext.current
    val photos = app.store.photos
    if (photos.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    val pager = rememberPagerState(initialPage = photos.indexOf(start).coerceAtLeast(0)) { photos.size }
    var confirmDelete by remember { mutableStateOf<File?>(null) }
    val current = photos.getOrNull(pager.currentPage.coerceIn(0, photos.size - 1))

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, modifier = Modifier.fillMaxSize(), key = { photos.getOrNull(it)?.path ?: it.toString() }) { page ->
            val file = photos.getOrNull(page) ?: return@HorizontalPager
            var bitmap by remember(file, file.lastModified()) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(file, file.lastModified()) { bitmap = withContext(Dispatchers.IO) { PhotoStore.decodeUpright(file, 2400) } }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val b = bitmap
                if (b != null) ZoomablePhoto(b)
                else CircularProgressIndicator(color = Palette.accent)
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ViewerButton(Glyph.Back, "Back", onClose)
            Text(
                current?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.lastModified())) } ?: "",
                color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp).weight(1f),
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 40.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ViewerButton(Glyph.Share, "Share") { current?.let { context.startActivity(app.store.shareIntent(it)) } }
            ViewerButton(Glyph.Edit, "Edit") { current?.let(onEdit) }
            ViewerButton(Glyph.Trash, "Delete") { confirmDelete = current }
        }
    }
    confirmDelete?.let { file ->
        LumiqDialog(
            "Delete photo?", onDismiss = { confirmDelete = null },
            primary = "Delete" to { app.store.delete(file); confirmDelete = null }, secondary = "Cancel" to { confirmDelete = null }, destructive = true,
        ) { DialogText("This removes it from the Lumiq library. Copies already saved to your Gallery stay there.") }
    }
}

@Composable
private fun ZoomablePhoto(bitmap: Bitmap) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val viewport = remember(bitmap, size) { PhotoViewport(size, IntSize(bitmap.width, bitmap.height)) }
    var zoom by remember(viewport) { mutableStateOf(PhotoZoom()) }
    val scope = rememberCoroutineScope()
    var animation by remember { mutableStateOf<Job?>(null) }

    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
            .pointerInput(viewport) {
                detectTapGestures(onDoubleTap = { tap ->
                    animation?.cancel()
                    val start = zoom
                    val end = viewport.doubleTap(start, tap)
                    animation = scope.launch {
                        animate(0f, 1f, animationSpec = tween(220)) { t, _ ->
                            zoom = viewport.bounded(
                                start.scale + (end.scale - start.scale) * t,
                                start.offset + (end.offset - start.offset) * t,
                            )
                        }
                        zoom = end
                    }
                })
            }
            .pointerInput(viewport) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    animation?.cancel()
                    // A normal single-finger swipe belongs to the pager. Once a pinch
                    // starts, keep the gesture until the last finger is lifted.
                    var handling = zoom.scale > 1f
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } > 1) handling = true
                        if (handling && event.changes.any { it.pressed && it.previousPressed }) {
                            zoom = viewport.transform(
                                zoom, event.calculateCentroid(useCurrent = false),
                                event.calculatePan(), event.calculateZoom(),
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        Image(
            bitmap.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.offset.x
                translationY = zoom.offset.y
            },
        )
    }
}

@Composable
private fun ViewerButton(glyph: Glyph, label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(Color(0xB3111118)).border(1.dp, Palette.stroke, RoundedCornerShape(50))
            .clickable(onClickLabel = label, onClick = onClick).padding(13.dp),
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(glyph, Color.White, 22.dp) }
}
