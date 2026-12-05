package io.github.buildinprogresstech.expenses

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Receives a photo or PDF shared from another app and queues it to be read. It has no screen and its own task, so a
 * share is handled whether or not the app is already open; it stays until the file is copied (the share's read
 * permission ends with this activity).
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = if (intent?.action == Intent.ACTION_SEND) IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) else null
        if (uri == null || savedInstanceState != null) { finish(); return }
        val app = application as ExpenseApp
        // Back during the copy would cancel it and lose the share without a message.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
        lifecycleScope.launch {
            val message = importUri(this@ShareActivity, app, uri)
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
