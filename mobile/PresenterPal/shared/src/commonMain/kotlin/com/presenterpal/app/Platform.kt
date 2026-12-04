package com.presenterpal.app

interface Platform {
    val name: String
    val deviceLabel: String
}

expect fun getPlatform(): Platform