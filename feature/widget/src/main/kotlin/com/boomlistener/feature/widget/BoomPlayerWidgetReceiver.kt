// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

class BoomPlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BoomPlayerWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        BoomWidgetUpdates.start(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        BoomWidgetUpdates.stop()
    }
}
