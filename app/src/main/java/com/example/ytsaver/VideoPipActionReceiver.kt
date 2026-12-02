package com.example.ytsaver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class VideoPipActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val actionName = intent.action
            ?.takeIf { it.startsWith(ACTION_PREFIX) }
            ?.removePrefix(ACTION_PREFIX)
            ?: return
        val action = BrowserPipAction.values().firstOrNull { it.name == actionName } ?: return
        val sourceName = intent.getStringExtra(EXTRA_SOURCE) ?: return
        val source = VideoMiniSource.values().firstOrNull { it.name == sourceName } ?: return
        PipVideoActionBridge.dispatch(context, source, action)
    }

    companion object {
        const val EXTRA_SOURCE = "com.example.ytsaver.extra.PIP_VIDEO_SOURCE"
        private const val ACTION_PREFIX = "com.example.ytsaver.action.VIDEO_PIP_"
    }
}
