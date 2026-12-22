package com.novabox.tv.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.novabox.tv.data.HomeRow

/**
 * Opened by a Continue watching card on the TV's home screen (2.7). Shows nothing itself: it hands
 * the title to [MainActivity], closing a player that was left open, so there is only ever one
 * Lodestar running. It can only start titles already in this TV's Continue watching.
 */
class ResumeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // Reopened from the recent-apps list: just open Lodestar, the card was picked long ago.
        val old = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val data = intent.data?.takeIf { it.isHierarchical && !old }
        if (data != null) {
            open.putExtra(HomeRow.EXTRA_PROFILE, data.getQueryParameter("profile"))
                .putExtra(HomeRow.EXTRA_KEY, data.getQueryParameter("key"))
        }
        startActivity(open)
        finish()
    }
}
