package com.example.levelgauge

import com.example.levelgauge.ble.Link

/** One-line connection status shared by the phone UI and the car screen. */
fun linkText(link: Link, message: String?): String = message ?: when (link) {
    Link.IDLE -> "Not connected"
    Link.SCANNING -> "Looking for LevelGuage…"
    Link.CONNECTING -> "Connecting…"
    Link.PAIRING -> "Pairing: enter the 6-digit passkey when Android asks"
    Link.CONNECTED -> "Connected"
}
