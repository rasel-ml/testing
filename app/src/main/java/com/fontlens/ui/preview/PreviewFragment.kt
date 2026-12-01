package com.fontlens.ui.preview

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.doOnLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.fontlens.R
import com.fontlens.data.FontItem
import com.fontlens.data.FontRepository
import com.fontlens.databinding.FragmentPreviewBinding
import com.fontlens.ui.DeleteFontDialog
import com.fontlens.utils.FontImporter
import com.fontlens.utils.FontLoader
import com.fontlens.utils.StorageDeleteHelper
import com.fontlens.utils.ThemeManager
import com.fontlens.utils.TypefaceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Text-style choices that persist while the app process lives (shared by every preview screen). */
object PreviewState {
    const val ALIGN_LEFT = 0
    const val ALIGN_CENTER = 1
    const val ALIGN_RIGHT = 2
    const val ALIGN_JUSTIFY = 3
    const val MIN_SIZE = 8
    const val MAX_SIZE = 160
    const val DEFAULT_SIZE = 32

    var isBold = false
    var isItalic = false
    var fontSize = DEFAULT_SIZE
    var fontColor: Int? = null
    var bgColor: Int? = null
    var textAlign = ALIGN_LEFT
    var bgImageUri: Uri? = null
}

/**
 * Preview of one font. Used both inside the app (library / favorites) and, with `tempMode=true`, by
 * [com.fontlens.FontPreviewActivity] for fonts opened from other apps.
 */
class PreviewFragment : Fragment() {

    private var _binding: FragmentPreviewBinding? = null
    private val binding get() = _binding!!

    private val tempMode get() = requireArguments().getBoolean("tempMode", false)
    private var font: FontItem? = null
    private var bgImageJob: kotlinx.coroutines.Job? = null

    private val deleter = StorageDeleteHelper(this) { deleted, _ ->
        if (deleted.isNotEmpty()) { FontRepository.removeByUris(deleted); leave() }
        else context?.let { Toast.makeText(it, R.string.toast_delete_failed, Toast.LENGTH_SHORT).show() }
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && _binding != null) {
            PreviewState.bgImageUri = uri
            PreviewState.bgColor = null
            applyBgImage(uri)
        }
    }

    private val requestStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) capture() else toast(getString(R.string.capture_permission_denied))
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPreviewBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.toolbar.setNavigationOnClickListener { leave() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })

        val id = requireArguments().getString("fontId") ?: run { leave(); return }
        val existing = FontRepository.getById(id)
        if (existing != null) { setup(existing); return }
        if (!tempMode) { leave(); return }

        // Font handed over by another app: parse it here (also covers rotation / process restart).
        binding.root.visibility = View.INVISIBLE
        val uri = requireActivity().intent?.data
        if (uri == null) { leave(); return }
        viewLifecycleOwner.lifecycleScope.launch {
            val ctx = requireContext().applicationContext
            val loaded = withContext(Dispatchers.IO) {
                FontLoader.load(ctx, uri, FontLoader.getFileName(ctx, uri), "", "", FontRepository.settings.langCoverageThreshold)
            }
            if (loaded == null) {
                Toast.makeText(ctx, R.string.not_supported_font, Toast.LENGTH_LONG).show()
                requireActivity().finish()
                return@launch
            }
            FontRepository.addTempFont(loaded)
            binding.root.visibility = View.VISIBLE
            setup(loaded)
        }
    }

    private fun leave() {
        if (!findNavController().popBackStack()) requireActivity().finish()
    }

    private fun toast(msg: String) { context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() } }

    // ── setup ───────────────────────────────────────────────────────────────

    private fun setup(f: FontItem) {
        font = f
        val p = ThemeManager.activePalette
        binding.tvFontName.text = f.meta.family.ifEmpty { f.displayName }

        binding.etPreview.setText(requireArguments().getString("initialSampleText").orEmpty()
            .ifEmpty { FontRepository.getSampleText(f) })

        // sub-screens
        val args = bundleOf("fontId" to f.id)
        binding.btnGlyph.setOnClickListener { findNavController().navigate(R.id.glyphFragment, args) }
        binding.btnMeta.setOnClickListener { findNavController().navigate(R.id.metaFragment, args) }
        binding.btnInfo.setOnClickListener { findNavController().navigate(R.id.fontInfoFragment, args) }

        binding.btnFavorite.setOnClickListener { FontRepository.toggleFavorite(f.id) }
        binding.btnAddToLibrary.setOnClickListener { addToLibrary() }
        binding.btnDelete.setOnClickListener {
            DeleteFontDialog.show(
                requireContext(), f,
                onRemoveFromLibrary = { FontRepository.hideFromLibrary(setOf(f.id)); leave() },
                onDeletePermanently = { deleter.delete(listOf(f.uri)) }
            )
        }
        binding.btnReset.setOnClickListener { resetStyle(); applyAll() }
        binding.btnCapture.setOnClickListener { capture() }
        binding.btnBgImage.setOnClickListener { pickImage.launch("image/*") }
        binding.btnAlign.setOnClickListener { showAlignPopup(it) }

        binding.btnBold.setOnClickListener { PreviewState.isBold = !PreviewState.isBold; applyTypeface(); updateStyleButtons() }
        binding.btnItalic.setOnClickListener { PreviewState.isItalic = !PreviewState.isItalic; applyTypeface(); updateStyleButtons() }

        binding.btnFontColor.setOnClickListener {
            ColorPickerDialog.show(requireContext(), getString(R.string.font_color), fontColor()) { c ->
                PreviewState.fontColor = c; applyColors()
            }
        }
        binding.btnBgColor.setOnClickListener {
            ColorPickerDialog.show(requireContext(), getString(R.string.background_color), bgColor()) { c ->
                PreviewState.bgColor = c; PreviewState.bgImageUri = null; applyColors()
            }
        }

        binding.seekbarSize.max = PreviewState.MAX_SIZE - PreviewState.MIN_SIZE
        binding.seekbarSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) setSize(progress + PreviewState.MIN_SIZE)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        binding.btnSizeMinus.setOnClickListener { setSize(PreviewState.fontSize - 2) }
        binding.btnSizePlus.setOnClickListener { setSize(PreviewState.fontSize + 2) }

        tooltip(binding.btnInfo, R.string.tooltip_font_info)
        tooltip(binding.btnMeta, R.string.tooltip_font_metadata)
        tooltip(binding.btnGlyph, R.string.tooltip_glyph_map)
        tooltip(binding.btnDelete, R.string.tooltip_delete)
        tooltip(binding.btnFavorite, R.string.tooltip_favorite)
        tooltip(binding.btnReset, R.string.tooltip_reset)
        tooltip(binding.btnBold, R.string.tooltip_bold)
        tooltip(binding.btnItalic, R.string.tooltip_italic)
        tooltip(binding.btnAlign, R.string.tooltip_alignment)
        tooltip(binding.btnFontColor, R.string.tooltip_text_color)
        tooltip(binding.btnBgColor, R.string.tooltip_bg_color)
        tooltip(binding.btnBgImage, R.string.tooltip_bg_image)
        tooltip(binding.btnCapture, R.string.tooltip_capture)

        applyAll()
        loadTypeface(f)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    FontRepository.fonts.collect {
                        val inLibrary = FontRepository.isInLibrary(f.id)
                        binding.btnAddToLibrary.visibility = if (!inLibrary) View.VISIBLE else View.GONE
                        binding.btnDelete.visibility = if (inLibrary) View.VISIBLE else View.GONE
                        binding.btnFavorite.visibility = if (inLibrary) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    FontRepository.favorites.collect { favs ->
                        val fav = f.id in favs
                        binding.btnFavorite.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline)
                        binding.btnFavorite.imageTintList = ColorStateList.valueOf(if (fav) p.accent else p.textMuted)
                    }
                }
            }
        }
    }

    private fun tooltip(v: View, res: Int) {
        val text = getString(res)
        v.contentDescription = text
        TooltipCompat.setTooltipText(v, text)
    }

    private fun addToLibrary() {
        val f = font ?: return
        binding.btnAddToLibrary.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            val copy = FontImporter.copyIntoLibrary(requireContext().applicationContext, f)
            if (copy == null) {
                toast(getString(R.string.add_failed))
            } else {
                font = copy
                FontRepository.addTempFont(copy)
                FontRepository.addFonts(listOf(copy))
                toast(getString(R.string.added_to_library))
            }
            _binding?.btnAddToLibrary?.isEnabled = true
        }
    }

    // ── styling ─────────────────────────────────────────────────────────────

    private fun fontColor() = PreviewState.fontColor ?: ThemeManager.activePalette.textPrimary
    private fun bgColor() = PreviewState.bgColor ?: ThemeManager.activePalette.bgPrimary

    private fun resetStyle() = with(PreviewState) {
        isBold = false; isItalic = false; fontSize = DEFAULT_SIZE
        fontColor = null; bgColor = null; textAlign = ALIGN_LEFT; bgImageUri = null
    }

    private fun applyAll() {
        setSize(PreviewState.fontSize)
        applyColors()
        applyAlign()
        updateStyleButtons()
        applyTypeface()
    }

    private fun setSize(raw: Int) {
        val size = raw.coerceIn(PreviewState.MIN_SIZE, PreviewState.MAX_SIZE)
        PreviewState.fontSize = size
        binding.tvSizeLabel.text = getString(R.string.font_size_sp, size)
        binding.etPreview.textSize = size.toFloat()          // sp
        binding.seekbarSize.progress = size - PreviewState.MIN_SIZE
    }

    private fun applyColors() {
        val fc = fontColor()
        binding.etPreview.setTextColor(fc)
        binding.fontColorIndicator.setBackgroundColor(fc)
        val image = PreviewState.bgImageUri
        if (image != null) {
            applyBgImage(image)
        } else {
            val bg = bgColor()
            bgImageJob?.cancel()
            binding.ivBgImage.setImageDrawable(null)
            binding.ivBgImage.visibility = View.GONE
            binding.scrollPreview.setBackgroundColor(bg)
            binding.etPreview.setBackgroundColor(bg)
            binding.bgColorIndicator.setBackgroundColor(bg)
        }
    }

    // Layout.JUSTIFICATION_MODE_* are the right constants below API 29 (minSdk is 26); lint only knows LineBreaker.
    @android.annotation.SuppressLint("WrongConstant")
    private fun applyAlign() {
        val a = PreviewState.textAlign
        val h = when (a) {
            PreviewState.ALIGN_CENTER -> Gravity.CENTER_HORIZONTAL
            PreviewState.ALIGN_RIGHT -> Gravity.END
            else -> Gravity.START
        }
        binding.etPreview.gravity = h or Gravity.TOP
        binding.etPreview.justificationMode =
            if (a == PreviewState.ALIGN_JUSTIFY) Layout.JUSTIFICATION_MODE_INTER_WORD else Layout.JUSTIFICATION_MODE_NONE
        val p = ThemeManager.activePalette
        binding.btnAlign.setImageResource(alignIcon(a))
        binding.btnAlign.imageTintList = ColorStateList.valueOf(if (a != PreviewState.ALIGN_LEFT) p.accent else p.textMuted)
    }

    private fun alignIcon(a: Int) = when (a) {
        PreviewState.ALIGN_CENTER -> R.drawable.ic_align_center
        PreviewState.ALIGN_RIGHT -> R.drawable.ic_align_right
        PreviewState.ALIGN_JUSTIFY -> R.drawable.ic_align_justify
        else -> R.drawable.ic_align_left
    }

    private fun updateStyleButtons() {
        val p = ThemeManager.activePalette
        val bold = PreviewState.isBold
        val italic = PreviewState.isItalic
        binding.btnBold.setTextColor(if (bold) p.accent else p.textMuted)
        binding.btnItalic.setTextColor(if (italic) p.accent else p.textMuted)
        binding.btnBold.setBackgroundResource(if (bold) R.drawable.bg_style_btn_active else R.drawable.bg_style_btn)
        binding.btnItalic.setBackgroundResource(if (italic) R.drawable.bg_style_btn_active else R.drawable.bg_style_btn)
    }

    private fun loadTypeface(f: FontItem) {
        if (TypefaceLoader.getTypeface(f.id) != null) { applyTypeface(); return }
        viewLifecycleOwner.lifecycleScope.launch {
            val tf = TypefaceLoader.load(requireContext().applicationContext, f.id, f.uri)
            if (tf == null) toast(getString(R.string.font_load_failed))
            _binding?.let { applyTypeface() }
        }
    }

    private fun applyTypeface() {
        val f = font ?: return
        val tf = TypefaceLoader.getTypeface(f.id) ?: return
        val style = when {
            PreviewState.isBold && PreviewState.isItalic -> Typeface.BOLD_ITALIC
            PreviewState.isBold -> Typeface.BOLD
            PreviewState.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        binding.etPreview.setTypeface(tf, style)
    }

    private fun showAlignPopup(anchor: View) {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val p = ThemeManager.activePalette
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_style_btn)
            val pad = (6 * dp).toInt(); setPadding(pad, pad, pad, pad)
        }
        val popup = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.elevation = 8f * dp
        val names = mapOf(
            PreviewState.ALIGN_LEFT to R.string.align_left, PreviewState.ALIGN_CENTER to R.string.align_center,
            PreviewState.ALIGN_RIGHT to R.string.align_right, PreviewState.ALIGN_JUSTIFY to R.string.align_justify)
        for (a in listOf(PreviewState.ALIGN_LEFT, PreviewState.ALIGN_CENTER, PreviewState.ALIGN_RIGHT, PreviewState.ALIGN_JUSTIFY)) {
            val active = PreviewState.textAlign == a
            row.addView(ImageView(ctx).apply {
                setImageResource(alignIcon(a))
                contentDescription = getString(names.getValue(a))
                val size = (44 * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins((2 * dp).toInt(), 0, (2 * dp).toInt(), 0) }
                setBackgroundResource(if (active) R.drawable.bg_style_btn_active else R.drawable.bg_style_btn)
                imageTintList = ColorStateList.valueOf(if (active) p.accent else p.textMuted)
                val ip = (10 * dp).toInt(); setPadding(ip, ip, ip, ip)
                setOnClickListener { PreviewState.textAlign = a; applyAlign(); popup.dismiss() }
            })
        }
        popup.showAsDropDown(anchor, 0, -(anchor.height + (52 * dp).toInt()))
    }

    // ── background image ────────────────────────────────────────────────────

    private fun applyBgImage(uri: Uri) {
        val b = binding
        b.ivBgImage.visibility = View.VISIBLE
        b.scrollPreview.setBackgroundColor(Color.TRANSPARENT)
        b.etPreview.setBackgroundColor(Color.TRANSPARENT)
        bgImageJob?.cancel()
        b.scrollPreview.doOnLayout { ref ->
            val w = ref.width; val h = ref.height
            if (w <= 0 || h <= 0 || _binding == null) return@doOnLayout
            val ctx = requireContext().applicationContext
            bgImageJob = viewLifecycleOwner.lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeCropped(ctx, uri, w, h) }
                if (bmp == null) {
                    toast(getString(R.string.image_load_failed))
                    PreviewState.bgImageUri = null
                    _binding?.let { applyColors() }
                } else _binding?.let {
                    it.ivBgImage.scaleType = ImageView.ScaleType.FIT_XY
                    it.ivBgImage.setImageBitmap(bmp)
                }
            }
        }
    }

    /** Decodes [uri] at a sensible sample size and centre-crops it to exactly w × h. */
    private fun decodeCropped(ctx: android.content.Context, uri: Uri, w: Int, h: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        var sw = bounds.outWidth; var sh = bounds.outHeight
        while (sw / 2 >= w && sh / 2 >= h) { sample *= 2; sw /= 2; sh /= 2 }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        if (bmp == null) null else {
            val scale = maxOf(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
            val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(w), (bmp.height * scale).toInt().coerceAtLeast(h), true)
            if (scaled !== bmp) bmp.recycle()
            val x = ((scaled.width - w) / 2).coerceAtLeast(0)
            val y = ((scaled.height - h) / 2).coerceAtLeast(0)
            val out = Bitmap.createBitmap(scaled, x, y, minOf(w, scaled.width), minOf(h, scaled.height))
            if (out !== scaled) scaled.recycle()
            out
        }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    // ── capture ─────────────────────────────────────────────────────────────

    private fun capture() {
        val f = font ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE); return
        }
        val scroll = binding.scrollPreview
        val w = scroll.width.coerceAtLeast(1); val h = scroll.height.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (PreviewState.bgImageUri != null && binding.ivBgImage.drawable != null) binding.ivBgImage.draw(canvas)
        else canvas.drawColor(bgColor())
        val cursor = binding.etPreview.isCursorVisible
        binding.etPreview.isCursorVisible = false
        scroll.draw(canvas)
        binding.etPreview.isCursorVisible = cursor

        val safe = (f.meta.family.ifEmpty { f.displayName }).replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(40)
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val name = "FontLens_${safe}_$stamp.png"
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) { savePng(ctx, bmp, name) }
            bmp.recycle()
            if (error == null) toast(getString(R.string.capture_saved)) else toast(getString(R.string.capture_failed, error))
        }
    }

    /** @return null on success, otherwise a short error message. */
    private fun savePng(ctx: android.content.Context, bmp: Bitmap, name: String): String? {
        val resolver = ctx.contentResolver
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FontLens")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return "insert failed"
                try {
                    resolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: error("no stream")
                    values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)     // don't leave a pending/empty entry behind
                    throw e
                }
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "FontLens").apply { mkdirs() }
                val file = File(dir, name)
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                android.media.MediaScannerConnection.scanFile(ctx, arrayOf(file.absolutePath), arrayOf("image/png"), null)
            }
            null
        } catch (e: Exception) { e.message ?: "error" }
    }

    override fun onDestroyView() {
        bgImageJob?.cancel()
        _binding = null
        super.onDestroyView()
    }
}
