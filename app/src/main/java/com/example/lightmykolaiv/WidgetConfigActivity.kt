package com.example.lightmykolaiv

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WidgetConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        limitFontScale(newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setResult(Activity.RESULT_CANCELED)

        appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            appWidgetId = intent.getIntExtra("appWidgetId", AppWidgetManager.INVALID_APPWIDGET_ID)
        }

        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val defaultQueue = "${prefs.getInt("selected_group", 1)}.${prefs.getInt("selected_subgroup", 1)}"
        val currentQueue = if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            prefs.getString("widget_queue_$appWidgetId", defaultQueue) ?: defaultQueue
        } else {
            defaultQueue
        }

        setContent {
            AppMaterialTheme {
                QueuePicker(currentQueue, onPick = ::saveAndFinish, onDismiss = ::finish)
            }
        }
    }

    private fun saveAndFinish(queueKey: String) {
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            prefs.edit().putString("widget_queue_$appWidgetId", queueKey).commit()
        }

        // Не привязываем к Activity: она закроется раньше, чем виджет перерисуется
        val appContext = applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            PowerWidget.refreshAll(appContext)
        }

        val resultValue = Intent().apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        setResult(Activity.RESULT_OK, resultValue)
        finish()
    }
}

/** Небольшое окно с сеткой очередей. Нажатие на очередь сразу её сохраняет, нажатие мимо окна закрывает его. */
@Composable
fun QueuePicker(currentQueue: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val isDark = isSystemInDarkTheme()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onDismiss)
            .safeDrawingPadding()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 296.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(if (isDark) Color(0xFF1E212B) else Color.White)
                // Нажатия между кнопками не должны закрывать окно
                .pointerInput(Unit) { detectTapGestures {} }
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Черга для віджета",
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                fontSize = 17.sp.scaledUpTo(1.3f),
                fontWeight = FontWeight.Bold,
                color = if (isDark) Color.White else Color(0xFF1F2937)
            )
            (1..6).flatMap { listOf("$it.1", "$it.2") }.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { queue ->
                        val isSelected = queue == currentQueue
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    when {
                                        isSelected -> AppAccent
                                        isDark -> Color(0xFF282C38)
                                        else -> Color(0xFFEEF1F6)
                                    }
                                )
                                .clickable { onPick(queue) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                queue,
                                fontSize = 16.sp.scaledUpTo(1.3f),
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected || !isDark) Color(0xFF1F2937) else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
