package ca.uwaterloo.cs346

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform