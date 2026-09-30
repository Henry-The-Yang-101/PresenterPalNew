package com.presenterpal.app

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform