package com.whatcode.plugins

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.whatcode.plugins.web.PluginLinks

/**
 * Where an install link from a web page arrives. It is open to other apps, so it takes nothing but the repository the
 * link names, read by [PluginLinks.fromLink], and only opens the review of its newest version, with the list of its
 * versions behind it. It shows nothing itself and installs nothing.
 */
class PluginLinkActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = intent?.dataString?.let { PluginLinks.fromLink(it) }
        if (repo == null) Toast.makeText(this, "This is not a plugin link", Toast.LENGTH_LONG).show()
        else startActivity(PluginAddActivity.intentFor(this, repo.url, review = true))
        finish()
    }
}
