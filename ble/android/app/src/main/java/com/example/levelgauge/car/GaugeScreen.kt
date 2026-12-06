package com.example.levelgauge.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarText
import androidx.car.app.model.ForegroundCarColorSpan
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.levelgauge.GaugeApp
import com.example.levelgauge.LevelStatus
import com.example.levelgauge.ble.GaugeClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Car screen: roll and pitch as two grid cells. Each cell's image is the angle drawn on
 * a green / amber / red tile and the advice line is coloured the same way, so a glance
 * is enough. Android Auto limits how often a template may refresh, so updates are
 * skipped when nothing visible changed and capped at one per [REFRESH_MS].
 */
class GaugeScreen(carContext: CarContext) : Screen(carContext) {
    private val app = carContext.applicationContext as GaugeApp
    private var model = currentModel()

    init {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.gauge.state.collect {
                    val next = currentModel()
                    if (next != model) {
                        model = next
                        invalidate()
                        delay(REFRESH_MS)  // latest state is picked up after the pause
                    }
                }
            }
        }
    }

    private fun currentModel() = buildCarModel(
        app.gauge.state.value,
        app.settings.flipRoll.value,
        app.settings.flipPitch.value,
        app.client.hasPermissions(),
    )

    override fun onGetTemplate(): Template {
        val m = model
        return when {
            m.needsPermission -> permissionTemplate(m.headline)
            m.cells.isEmpty() -> GridTemplate.Builder()
                .setTitle(m.headline)
                .setHeaderAction(Action.APP_ICON)
                .setLoading(true)
                .build()
            else -> {
                val list = ItemList.Builder()
                // The grid packs items to the left. One invisible tile in front moves the
                // two real ones toward the middle (exactly centred on a four-tile-wide grid).
                list.addItem(GridItem.Builder().setImage(blank(), GridItem.IMAGE_TYPE_LARGE).build())
                m.cells.forEach { c ->
                    list.addItem(
                        GridItem.Builder()
                            .setTitle(c.title)
                            .setText(coloured(c.advice, c.status))
                            .setImage(tile(c.angle, c.status), GridItem.IMAGE_TYPE_LARGE)
                            .build(),
                    )
                }
                GridTemplate.Builder()
                    .setTitle(m.headline)
                    .setHeaderAction(Action.APP_ICON)
                    .setSingleList(list.build())
                    .apply {
                        // Default is the smallest tiles. Larger item sizes need a newer host.
                        if (carContext.carAppApiLevel >= LARGE_ITEMS_API_LEVEL) {
                            setItemSize(GridTemplate.ITEM_SIZE_LARGE)
                        }
                    }
                    .build()
            }
        }
    }

    private fun permissionTemplate(message: String): Template =
        MessageTemplate.Builder(message)
            .setTitle("Level Gauge")
            .setHeaderAction(Action.APP_ICON)
            .addAction(
                Action.Builder()
                    .setTitle("Grant on phone")
                    .setOnClickListener(ParkedOnlyOnClickListener.create {
                        carContext.requestPermissions(GaugeClient.requiredPermissions()) { granted, _ ->
                            if (app.client.hasPermissions()) app.client.start("car")
                            model = currentModel()
                            invalidate()
                        }
                    })
                    .build(),
            )
            .build()

    private fun coloured(text: String, status: LevelStatus): CarText {
        val s = SpannableString(text)
        s.setSpan(
            ForegroundCarColorSpan.create(carColor(status)),
            0, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE,
        )
        return CarText.create(s)
    }

    private fun carColor(s: LevelStatus) = when (s) {
        LevelStatus.LEVEL -> CarColor.GREEN
        LevelStatus.CLOSE -> CarColor.YELLOW
        LevelStatus.OFF -> CarColor.RED
    }

    /** Fully transparent image, used as an invisible spacer tile. */
    private fun blank(): CarIcon {
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)  // all zero = transparent
        return CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build()
    }

    /** Angle text on a coloured rounded tile, drawn as a bitmap. */
    private fun tile(angle: String, status: LevelStatus): CarIcon {
        val size = 384
        val bg = when (status) {
            LevelStatus.LEVEL -> 0xFF2E7D32.toInt()
            LevelStatus.CLOSE -> 0xFFF9A825.toInt()
            LevelStatus.OFF -> 0xFFC62828.toInt()
        }
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawRoundRect(
            0f, 0f, size.toFloat(), size.toFloat(), 48f, 48f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg },
        )
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (status == LevelStatus.CLOSE) Color.BLACK else Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = 170f
        }
        while (text.measureText(angle) > size * 0.9f) text.textSize -= 6f  // shrink to fit
        canvas.drawText(angle, size / 2f, size / 2f - (text.ascent() + text.descent()) / 2f, text)
        return CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build()
    }

    private companion object {
        const val REFRESH_MS = 1000L
        const val LARGE_ITEMS_API_LEVEL = 7
    }
}
