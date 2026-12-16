package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.SavedStateHandle
import com.example.model.WatermarkConfig
import com.example.model.WatermarkFont
import com.example.model.WatermarkLogoAlignment
import com.example.model.WatermarkLogoType
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle
import com.example.model.WatermarkTextAlignment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lightweight persisted Photo Editor session draft shared between [SavedStateHandle]
 * and `cacheDir/editor_draft.json` so tapping the top-bar Camera icon pauses editing seamlessly
 * and tapping the viewfinder `Resume Edit` pill restores the exact state.
 *
 * Strictly ephemeral: automatically deleted on `✓ Save`, `✕ Discard`, app termination,
 * or fresh cold launch (`savedStateHandle == null`).
 */
data class PhotoEditorDraft(
    val imageUriString: String,
    val isImportedPhoto: Boolean = false,
    val isExternalSession: Boolean = false,
    val externalTempFilePath: String? = null,
    val snapshot: PhotoEditSnapshot = PhotoEditSnapshot(),
    val activeTab: EditorTab = EditorTab.ADJUST,
    val selectedTuneCategory: AdjustmentCategory = AdjustmentCategory.ALL,
    val selectedCurveChannel: ToneCurveChannel = ToneCurveChannel.RGB,
    val thumbnailPath: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

object EditorDraftManager {

    const val DRAFT_FILE_NAME = "editor_draft.json"
    const val DRAFT_THUMB_NAME = "editor_draft_thumb.jpg"
    const val SAVED_STATE_DRAFT_KEY = "studo_active_editor_draft_json"

    fun draftFile(context: Context): File = File(context.cacheDir, DRAFT_FILE_NAME)

    fun thumbnailFile(context: Context): File = File(context.cacheDir, DRAFT_THUMB_NAME)

    fun saveDraft(
        context: Context,
        savedStateHandle: SavedStateHandle?,
        draft: PhotoEditorDraft,
        previewBitmap: Bitmap? = null
    ): PhotoEditorDraft {
        val thumbPath = writeThumbnail(context, draft.imageUriString, previewBitmap)
        val enriched = draft.copy(
            thumbnailPath = thumbPath ?: draft.thumbnailPath,
            updatedAtMillis = System.currentTimeMillis()
        )
        val json = serializeDraft(enriched)
        savedStateHandle?.set(SAVED_STATE_DRAFT_KEY, json)
        try {
            val file = draftFile(context)
            file.parentFile?.mkdirs()
            val tmp = File(context.cacheDir, "$DRAFT_FILE_NAME.tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(file)) {
                file.writeText(json)
                tmp.delete()
            }
        } catch (_: Throwable) {}
        return enriched
    }

    fun loadDraft(context: Context, savedStateHandle: SavedStateHandle?): PhotoEditorDraft? {
        val fromState = savedStateHandle?.get<String>(SAVED_STATE_DRAFT_KEY)
        val rawJson = fromState?.takeIf { it.isNotBlank() } ?: try {
            val f = draftFile(context)
            if (f.exists() && f.length() > 0L) f.readText() else null
        } catch (_: Throwable) {
            null
        } ?: return null

        val parsed = deserializeDraft(rawJson) ?: run {
            clearDraft(context, savedStateHandle, deleteExternalTemp = false)
            return null
        }

        val uri = try {
            Uri.parse(parsed.imageUriString)
        } catch (_: Throwable) {
            null
        }
        if (uri == null || parsed.imageUriString.isBlank()) {
            clearDraft(context, savedStateHandle, deleteExternalTemp = false)
            return null
        }
        if ("file".equals(uri.scheme, ignoreCase = true)) {
            val path = uri.path
            if (path.isNullOrBlank() || !File(path).exists()) {
                clearDraft(context, savedStateHandle, deleteExternalTemp = false)
                return null
            }
        }
        return parsed
    }

    fun clearDraft(
        context: Context,
        savedStateHandle: SavedStateHandle?,
        deleteExternalTemp: Boolean = true
    ) {
        val existingTempPath = if (deleteExternalTemp) {
            readExternalTempPathFromSavedOrDisk(context, savedStateHandle)
        } else {
            null
        }
        try {
            savedStateHandle?.remove<String>(SAVED_STATE_DRAFT_KEY)
        } catch (_: Throwable) {}
        deleteFileQuietly(draftFile(context))
        deleteFileQuietly(File(context.cacheDir, "$DRAFT_FILE_NAME.tmp"))
        deleteFileQuietly(thumbnailFile(context))
        if (deleteExternalTemp && !existingTempPath.isNullOrBlank()) {
            deleteFileQuietly(File(existingTempPath))
        }
    }

    /**
     * Cold-launch and process-exit cleanup helper callable without a ViewModel or SavedStateHandle.
     */
    fun clearDraftFilesOnExit(context: Context) {
        val existingTempPath = readExternalTempPathFromSavedOrDisk(context, null)
        deleteFileQuietly(draftFile(context))
        deleteFileQuietly(File(context.cacheDir, "$DRAFT_FILE_NAME.tmp"))
        deleteFileQuietly(thumbnailFile(context))
        if (!existingTempPath.isNullOrBlank()) {
            deleteFileQuietly(File(existingTempPath))
        }
    }

    private fun readExternalTempPathFromSavedOrDisk(
        context: Context,
        savedStateHandle: SavedStateHandle?
    ): String? {
        return try {
            val raw = savedStateHandle?.get<String>(SAVED_STATE_DRAFT_KEY)
                ?: draftFile(context).takeIf { it.exists() }?.readText()
                ?: return null
            JSONObject(raw).optString("externalTempFilePath").takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeThumbnail(
        context: Context,
        imageUriString: String,
        previewBitmap: Bitmap?
    ): String? {
        val outFile = thumbnailFile(context)
        val thumbSide = 96
        var ownedTemp: Bitmap? = null
        return try {
            val source = if (previewBitmap != null && !previewBitmap.isRecycled && previewBitmap.width > 0 && previewBitmap.height > 0) {
                previewBitmap
            } else {
                null
            }
            if (source == null) {
                // Lightweight URI decode fallback at <= 128px if no bitmap supplied
                val uri = Uri.parse(imageUriString)
                val opts = android.graphics.BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                context.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, opts)
                }
                val maxSide = max(opts.outWidth, opts.outHeight)
                var sample = 1
                while (maxSide / (sample * 2) >= thumbSide) sample *= 2
                val decOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                ownedTemp = context.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, decOpts)
                }
            }
            val bmp = source ?: ownedTemp ?: return null
            val scale = thumbSide.toFloat() / max(bmp.width, bmp.height).coerceAtLeast(1).toFloat()
            val w = (bmp.width * scale).roundToInt().coerceAtLeast(1)
            val h = (bmp.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            if (scaled !== bmp) scaled.recycle()
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        } finally {
            ownedTemp?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun deleteFileQuietly(file: File?) {
        if (file == null) return
        try {
            if (file.exists()) file.delete()
        } catch (_: Throwable) {}
    }

    internal fun serializeDraft(draft: PhotoEditorDraft): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("imageUriString", draft.imageUriString)
        root.put("isImportedPhoto", draft.isImportedPhoto)
        root.put("isExternalSession", draft.isExternalSession)
        if (!draft.externalTempFilePath.isNullOrBlank()) {
            root.put("externalTempFilePath", draft.externalTempFilePath)
        }
        root.put("activeTab", draft.activeTab.name)
        root.put("selectedTuneCategory", draft.selectedTuneCategory.name)
        root.put("selectedCurveChannel", draft.selectedCurveChannel.name)
        if (!draft.thumbnailPath.isNullOrBlank()) {
            root.put("thumbnailPath", draft.thumbnailPath)
        }
        root.put("updatedAtMillis", draft.updatedAtMillis)
        root.put("snapshot", serializeSnapshot(draft.snapshot))
        return root.toString()
    }

    internal fun deserializeDraft(raw: String): PhotoEditorDraft? {
        return try {
            val root = JSONObject(raw)
            val uriStr = root.optString("imageUriString", "")
            if (uriStr.isBlank()) return null
            PhotoEditorDraft(
                imageUriString = uriStr,
                isImportedPhoto = root.optBoolean("isImportedPhoto", false),
                isExternalSession = root.optBoolean("isExternalSession", false),
                externalTempFilePath = root.optString("externalTempFilePath").takeIf { it.isNotBlank() },
                snapshot = deserializeSnapshot(root.optJSONObject("snapshot")),
                activeTab = enumValueOrDefault(root.optString("activeTab"), EditorTab.ADJUST),
                selectedTuneCategory = enumValueOrDefault(root.optString("selectedTuneCategory"), AdjustmentCategory.ALL),
                selectedCurveChannel = enumValueOrDefault(root.optString("selectedCurveChannel"), ToneCurveChannel.RGB),
                thumbnailPath = root.optString("thumbnailPath").takeIf { it.isNotBlank() },
                updatedAtMillis = root.optLong("updatedAtMillis", System.currentTimeMillis())
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun serializeSnapshot(s: PhotoEditSnapshot): JSONObject {
        val obj = JSONObject()
        obj.put("adjustments", serializeAdjustments(s.adjustments))
        obj.put("filter", s.filter.name)
        obj.put("filterIntensity", s.filterIntensity.toDouble())
        obj.put("crop", JSONObject().apply {
            put("rotationDegrees", s.crop.rotationDegrees)
            put("isFlippedHorizontal", s.crop.isFlippedHorizontal)
            put("isFlippedVertical", s.crop.isFlippedVertical)
            put("left", s.crop.cropRect.left.toDouble())
            put("top", s.crop.cropRect.top.toDouble())
            put("right", s.crop.cropRect.right.toDouble())
            put("bottom", s.crop.cropRect.bottom.toDouble())
            put("aspectRatio", s.crop.aspectRatio.name)
        })
        obj.put("drawingPaths", JSONArray().apply {
            s.drawingPaths.forEach { d ->
                put(JSONObject().apply {
                    put("id", d.id)
                    put("color", d.color.toArgb())
                    put("strokeWidth", d.strokeWidth.toDouble())
                    put("isEraser", d.isEraser)
                    put("opacity", d.opacity.toDouble())
                    put("brushType", d.brushType.name)
                    put("points", JSONArray().apply {
                        d.points.forEach { p ->
                            put(JSONObject().apply {
                                put("x", p.x.toDouble())
                                put("y", p.y.toDouble())
                            })
                        }
                    })
                })
            }
        })
        obj.put("textItems", JSONArray().apply {
            s.textItems.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id)
                    put("text", t.text)
                    put("color", t.color.toArgb())
                    put("textOpacity", t.textOpacity.toDouble())
                    put("fontSize", t.fontSize.toDouble())
                    put("fontFamily", t.fontFamily.name)
                    put("fontWeight", t.fontWeight)
                    put("isBold", t.isBold)
                    put("isItalic", t.isItalic)
                    put("textAlign", t.textAlign.name)
                    put("letterSpacing", t.letterSpacing.toDouble())
                    put("lineSpacing", t.lineSpacing.toDouble())
                    put("hasBackground", t.hasBackground)
                    put("backgroundStyle", t.backgroundStyle.name)
                    put("backgroundColor", t.backgroundColor.toArgb())
                    put("backgroundOpacity", t.backgroundOpacity.toDouble())
                    put("hasShadow", t.hasShadow)
                    put("hasOutline", t.hasOutline)
                    put("outlineColor", t.outlineColor.toArgb())
                    put("outlineWidth", t.outlineWidth.toDouble())
                    put("posX", t.positionPercent.x.toDouble())
                    put("posY", t.positionPercent.y.toDouble())
                    put("scale", t.scale.toDouble())
                    put("rotation", t.rotation.toDouble())
                })
            }
        })
        obj.put("stickerItems", JSONArray().apply {
            s.stickerItems.forEach { st ->
                put(JSONObject().apply {
                    put("id", st.id)
                    put("type", st.type.name)
                    if (st.customText != null) put("customText", st.customText)
                    put("posX", st.positionPercent.x.toDouble())
                    put("posY", st.positionPercent.y.toDouble())
                    put("scale", st.scale.toDouble())
                    put("rotation", st.rotation.toDouble())
                    put("isFavorite", st.isFavorite)
                    put("styleConfig", JSONObject().apply {
                        val c = st.styleConfig
                        put("backgroundColor", c.backgroundColor.toArgb())
                        put("textColor", c.textColor.toArgb())
                        put("borderColor", c.borderColor.toArgb())
                        put("opacity", c.opacity.toDouble())
                        put("borderThicknessDp", c.borderThicknessDp.toDouble())
                        put("cornerRadiusDp", c.cornerRadiusDp.toDouble())
                        put("fontFamily", c.fontFamily.name)
                        put("fontSizeSp", c.fontSizeSp.toDouble())
                        put("hasShadow", c.hasShadow)
                        put("visualStyle", c.visualStyle.name)
                        put("shape", c.shape.name)
                    })
                })
            }
        })
        s.watermarkConfig?.let { wm ->
            obj.put("watermarkConfig", serializeWatermark(wm))
        }
        return obj
    }

    private fun deserializeSnapshot(obj: JSONObject?): PhotoEditSnapshot {
        if (obj == null) return PhotoEditSnapshot()
        val adj = deserializeAdjustments(obj.optJSONObject("adjustments"))
        val filter = enumValueOrDefault(obj.optString("filter"), PhotoFilterType.ORIGINAL)
        val filterIntensity = obj.optDouble("filterIntensity", 1.0).toFloat()
        val cropObj = obj.optJSONObject("crop")
        val crop = if (cropObj != null) {
            CropState(
                rotationDegrees = cropObj.optInt("rotationDegrees", 0),
                isFlippedHorizontal = cropObj.optBoolean("isFlippedHorizontal", false),
                isFlippedVertical = cropObj.optBoolean("isFlippedVertical", false),
                cropRect = RectF(
                    cropObj.optDouble("left", 0.0).toFloat(),
                    cropObj.optDouble("top", 0.0).toFloat(),
                    cropObj.optDouble("right", 1.0).toFloat(),
                    cropObj.optDouble("bottom", 1.0).toFloat()
                ),
                aspectRatio = enumValueOrDefault(cropObj.optString("aspectRatio"), CropAspectRatio.ORIGINAL)
            )
        } else {
            CropState()
        }

        val pathsArr = obj.optJSONArray("drawingPaths")
        val drawingPaths = buildList {
            if (pathsArr != null) {
                for (i in 0 until pathsArr.length()) {
                    val d = pathsArr.optJSONObject(i) ?: continue
                    val ptsArr = d.optJSONArray("points") ?: JSONArray()
                    val pts = buildList {
                        for (j in 0 until ptsArr.length()) {
                            val pt = ptsArr.optJSONObject(j) ?: continue
                            add(Offset(pt.optDouble("x", 0.0).toFloat(), pt.optDouble("y", 0.0).toFloat()))
                        }
                    }
                    add(
                        DrawPathItem(
                            id = d.optString("id"),
                            points = pts,
                            color = Color(d.optInt("color", Color.White.toArgb())),
                            strokeWidth = d.optDouble("strokeWidth", 8.0).toFloat(),
                            isEraser = d.optBoolean("isEraser", false),
                            opacity = d.optDouble("opacity", 1.0).toFloat(),
                            brushType = enumValueOrDefault(d.optString("brushType"), DrawBrushType.PEN)
                        )
                    )
                }
            }
        }

        val textsArr = obj.optJSONArray("textItems")
        val textItems = buildList {
            if (textsArr != null) {
                for (i in 0 until textsArr.length()) {
                    val t = textsArr.optJSONObject(i) ?: continue
                    add(
                        TextOverlayItem(
                            id = t.optString("id"),
                            text = t.optString("text", ""),
                            color = Color(t.optInt("color", Color.White.toArgb())),
                            textOpacity = t.optDouble("textOpacity", 1.0).toFloat(),
                            fontSize = t.optDouble("fontSize", 24.0).toFloat(),
                            fontFamily = enumValueOrDefault(t.optString("fontFamily"), EditorFontFamily.MODERN_SANS),
                            fontWeight = t.optInt("fontWeight", 700),
                            isBold = t.optBoolean("isBold", true),
                            isItalic = t.optBoolean("isItalic", false),
                            textAlign = enumValueOrDefault(t.optString("textAlign"), EditorTextAlign.CENTER),
                            letterSpacing = t.optDouble("letterSpacing", 0.02).toFloat(),
                            lineSpacing = t.optDouble("lineSpacing", 1.15).toFloat(),
                            hasBackground = t.optBoolean("hasBackground", true),
                            backgroundStyle = enumValueOrDefault(t.optString("backgroundStyle"), TextBackgroundStyle.ROUNDED),
                            backgroundColor = Color(t.optInt("backgroundColor", 0xFF0C0E14.toInt())),
                            backgroundOpacity = t.optDouble("backgroundOpacity", 0.68).toFloat(),
                            hasShadow = t.optBoolean("hasShadow", true),
                            hasOutline = t.optBoolean("hasOutline", false),
                            outlineColor = Color(t.optInt("outlineColor", Color.Black.toArgb())),
                            outlineWidth = t.optDouble("outlineWidth", 2.0).toFloat(),
                            positionPercent = Offset(
                                t.optDouble("posX", 0.5).toFloat(),
                                t.optDouble("posY", 0.45).toFloat()
                            ),
                            scale = t.optDouble("scale", 1.0).toFloat(),
                            rotation = t.optDouble("rotation", 0.0).toFloat()
                        )
                    )
                }
            }
        }

        val stickersArr = obj.optJSONArray("stickerItems")
        val stickerItems = buildList {
            if (stickersArr != null) {
                for (i in 0 until stickersArr.length()) {
                    val st = stickersArr.optJSONObject(i) ?: continue
                    val type = enumValueOrDefault(st.optString("type"), StickerType.STUDIO_EMBLEM)
                    val scObj = st.optJSONObject("styleConfig")
                    val sc = if (scObj != null) {
                        BadgeStyleConfig(
                            backgroundColor = Color(scObj.optInt("backgroundColor", type.defaultStyle.backgroundColor.toArgb())),
                            textColor = Color(scObj.optInt("textColor", type.defaultStyle.textColor.toArgb())),
                            borderColor = Color(scObj.optInt("borderColor", type.defaultStyle.borderColor.toArgb())),
                            opacity = scObj.optDouble("opacity", type.defaultStyle.opacity.toDouble()).toFloat(),
                            borderThicknessDp = scObj.optDouble("borderThicknessDp", type.defaultStyle.borderThicknessDp.toDouble()).toFloat(),
                            cornerRadiusDp = scObj.optDouble("cornerRadiusDp", type.defaultStyle.cornerRadiusDp.toDouble()).toFloat(),
                            fontFamily = enumValueOrDefault(scObj.optString("fontFamily"), type.defaultStyle.fontFamily),
                            fontSizeSp = scObj.optDouble("fontSizeSp", type.defaultStyle.fontSizeSp.toDouble()).toFloat(),
                            hasShadow = scObj.optBoolean("hasShadow", type.defaultStyle.hasShadow),
                            visualStyle = enumValueOrDefault(scObj.optString("visualStyle"), type.defaultStyle.visualStyle),
                            shape = enumValueOrDefault(scObj.optString("shape"), type.defaultStyle.shape)
                        )
                    } else {
                        type.defaultStyle
                    }
                    add(
                        StickerOverlayItem(
                            id = st.optString("id"),
                            type = type,
                            customText = if (st.has("customText")) st.optString("customText") else null,
                            positionPercent = Offset(
                                st.optDouble("posX", 0.5).toFloat(),
                                st.optDouble("posY", 0.80).toFloat()
                            ),
                            scale = st.optDouble("scale", 1.0).toFloat(),
                            rotation = st.optDouble("rotation", 0.0).toFloat(),
                            styleConfig = sc,
                            isFavorite = st.optBoolean("isFavorite", false)
                        )
                    )
                }
            }
        }

        val wm = deserializeWatermark(obj.optJSONObject("watermarkConfig"))

        return PhotoEditSnapshot(
            adjustments = adj,
            filter = filter,
            filterIntensity = filterIntensity,
            crop = crop,
            drawingPaths = drawingPaths,
            textItems = textItems,
            stickerItems = stickerItems,
            watermarkConfig = wm
        )
    }

    private fun serializeAdjustments(a: PhotoAdjustmentState): JSONObject {
        return JSONObject().apply {
            put("exposure", a.exposure.toDouble())
            put("brightness", a.brightness.toDouble())
            put("contrast", a.contrast.toDouble())
            put("highlights", a.highlights.toDouble())
            put("shadows", a.shadows.toDouble())
            put("whites", a.whites.toDouble())
            put("blacks", a.blacks.toDouble())
            put("temperature", a.temperature.toDouble())
            put("tint", a.tint.toDouble())
            put("vibrance", a.vibrance.toDouble())
            put("saturation", a.saturation.toDouble())
            put("clarity", a.clarity.toDouble())
            put("texture", a.texture.toDouble())
            put("dehaze", a.dehaze.toDouble())
            put("sharpness", a.sharpness.toDouble())
            put("vignette", a.vignette.toDouble())
            put("grain", a.grain.toDouble())
            put("toneCurve", JSONObject().apply {
                put("rgb", serializeCurvePoints(a.toneCurve.rgbPoints))
                put("red", serializeCurvePoints(a.toneCurve.redPoints))
                put("green", serializeCurvePoints(a.toneCurve.greenPoints))
                put("blue", serializeCurvePoints(a.toneCurve.bluePoints))
            })
        }
    }

    private fun deserializeAdjustments(obj: JSONObject?): PhotoAdjustmentState {
        if (obj == null) return PhotoAdjustmentState()
        val tcObj = obj.optJSONObject("toneCurve")
        val tc = if (tcObj != null) {
            ToneCurveState(
                rgbPoints = deserializeCurvePoints(tcObj.optJSONArray("rgb")),
                redPoints = deserializeCurvePoints(tcObj.optJSONArray("red")),
                greenPoints = deserializeCurvePoints(tcObj.optJSONArray("green")),
                bluePoints = deserializeCurvePoints(tcObj.optJSONArray("blue"))
            )
        } else {
            ToneCurveState()
        }
        return PhotoAdjustmentState(
            exposure = obj.optDouble("exposure", 0.0).toFloat(),
            brightness = obj.optDouble("brightness", 0.0).toFloat(),
            contrast = obj.optDouble("contrast", 0.0).toFloat(),
            highlights = obj.optDouble("highlights", 0.0).toFloat(),
            shadows = obj.optDouble("shadows", 0.0).toFloat(),
            whites = obj.optDouble("whites", 0.0).toFloat(),
            blacks = obj.optDouble("blacks", 0.0).toFloat(),
            temperature = obj.optDouble("temperature", 0.0).toFloat(),
            tint = obj.optDouble("tint", 0.0).toFloat(),
            vibrance = obj.optDouble("vibrance", 0.0).toFloat(),
            saturation = obj.optDouble("saturation", 0.0).toFloat(),
            clarity = obj.optDouble("clarity", 0.0).toFloat(),
            texture = obj.optDouble("texture", 0.0).toFloat(),
            dehaze = obj.optDouble("dehaze", 0.0).toFloat(),
            sharpness = obj.optDouble("sharpness", 0.0).toFloat(),
            vignette = obj.optDouble("vignette", 0.0).toFloat(),
            grain = obj.optDouble("grain", 0.0).toFloat(),
            toneCurve = tc
        )
    }

    private fun serializeCurvePoints(points: List<ToneCurvePoint>): JSONArray {
        return JSONArray().apply {
            points.forEach { pt ->
                put(JSONObject().apply {
                    put("x", pt.x.toDouble())
                    put("y", pt.y.toDouble())
                })
            }
        }
    }

    private fun deserializeCurvePoints(arr: JSONArray?): List<ToneCurvePoint> {
        if (arr == null || arr.length() == 0) return ToneCurveState.DEFAULT_POINTS
        val pts = buildList {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                add(ToneCurvePoint(p.optDouble("x", 0.0).toFloat(), p.optDouble("y", 0.0).toFloat()))
            }
        }
        return ToneCurveState.sanitizePoints(pts)
    }

    private fun serializeWatermark(w: WatermarkConfig): JSONObject {
        return JSONObject().apply {
            put("isEnabled", w.isEnabled)
            put("style", w.style.name)
            put("customText", w.customText)
            put("secondaryText", w.secondaryText)
            put("position", w.position.name)
            put("customOffsetX", w.customOffsetX.toDouble())
            put("customOffsetY", w.customOffsetY.toDouble())
            put("font", w.font.name)
            put("isBold", w.isBold)
            put("fontSizeScale", w.fontSizeScale.toDouble())
            put("textColorHex", w.textColorHex)
            put("letterSpacing", w.letterSpacing.toDouble())
            put("hasShadow", w.hasShadow)
            put("textOpacity", w.textOpacity.toDouble())
            put("lineSpacing", w.lineSpacing.toDouble())
            put("textAlignment", w.textAlignment.name)
            put("logoType", w.logoType.name)
            if (w.customLogoUri != null) put("customLogoUri", w.customLogoUri)
            put("logoScale", w.logoScale.toDouble())
            put("logoOpacity", w.logoOpacity.toDouble())
            put("logoSpacingDp", w.logoSpacingDp)
            put("logoAlignment", w.logoAlignment.name)
            put("backgroundOpacity", w.backgroundOpacity.toDouble())
            put("backgroundColorHex", w.backgroundColorHex)
            put("borderThicknessDp", w.borderThicknessDp)
            put("cornerRadiusDp", w.cornerRadiusDp)
            put("paddingDp", w.paddingDp)
            put("rotationDegrees", w.rotationDegrees.toDouble())
            put("marginScale", w.marginScale.toDouble())
            put("showManufacturer", w.showManufacturer)
            put("showDateTime", w.showDateTime)
            put("showDeviceModel", w.showDeviceModel)
            put("showLensInfo", w.showLensInfo)
            put("showExifSpecs", w.showExifSpecs)
            put("showResolution", w.showResolution)
        }
    }

    private fun deserializeWatermark(obj: JSONObject?): WatermarkConfig? {
        if (obj == null) return null
        return WatermarkConfig(
            isEnabled = obj.optBoolean("isEnabled", false),
            style = enumValueOrDefault(obj.optString("style"), WatermarkStyle.LEICA_FRAME),
            customText = obj.optString("customText", "Shot on STU•D•O"),
            secondaryText = obj.optString("secondaryText", "OPTICAL SYSTEM · ULTRA HD"),
            position = enumValueOrDefault(obj.optString("position"), WatermarkPosition.FRAME_BORDER),
            customOffsetX = obj.optDouble("customOffsetX", 0.85).toFloat(),
            customOffsetY = obj.optDouble("customOffsetY", 0.92).toFloat(),
            font = enumValueOrDefault(obj.optString("font"), WatermarkFont.SANS_SERIF),
            isBold = obj.optBoolean("isBold", true),
            fontSizeScale = obj.optDouble("fontSizeScale", 1.0).toFloat(),
            textColorHex = obj.optString("textColorHex", "#FFFFFF"),
            letterSpacing = obj.optDouble("letterSpacing", 0.05).toFloat(),
            hasShadow = obj.optBoolean("hasShadow", true),
            textOpacity = obj.optDouble("textOpacity", 1.0).toFloat(),
            lineSpacing = obj.optDouble("lineSpacing", 1.15).toFloat(),
            textAlignment = enumValueOrDefault(obj.optString("textAlignment"), WatermarkTextAlignment.START),
            logoType = enumValueOrDefault(obj.optString("logoType"), WatermarkLogoType.APP_ICON),
            customLogoUri = if (obj.has("customLogoUri")) obj.optString("customLogoUri") else null,
            logoScale = obj.optDouble("logoScale", 1.0).toFloat(),
            logoOpacity = obj.optDouble("logoOpacity", 1.0).toFloat(),
            logoSpacingDp = obj.optInt("logoSpacingDp", 12),
            logoAlignment = enumValueOrDefault(obj.optString("logoAlignment"), WatermarkLogoAlignment.START),
            backgroundOpacity = obj.optDouble("backgroundOpacity", 1.0).toFloat(),
            backgroundColorHex = obj.optString("backgroundColorHex", "#FFFFFF"),
            borderThicknessDp = obj.optInt("borderThicknessDp", 0),
            cornerRadiusDp = obj.optInt("cornerRadiusDp", 0),
            paddingDp = obj.optInt("paddingDp", 16),
            rotationDegrees = obj.optDouble("rotationDegrees", 0.0).toFloat(),
            marginScale = obj.optDouble("marginScale", 1.0).toFloat(),
            showManufacturer = obj.optBoolean("showManufacturer", true),
            showDateTime = obj.optBoolean("showDateTime", true),
            showDeviceModel = obj.optBoolean("showDeviceModel", true),
            showLensInfo = obj.optBoolean("showLensInfo", true),
            showExifSpecs = obj.optBoolean("showExifSpecs", true),
            showResolution = obj.optBoolean("showResolution", false)
        )
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return try {
            enumValueOf<T>(name)
        } catch (_: Throwable) {
            fallback
        }
    }
}
