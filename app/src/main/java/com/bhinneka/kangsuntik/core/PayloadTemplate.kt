package com.bhinneka.kangsuntik.core

/**
 * Expands a payload template written with the placeholders people are used
 * to from "HTTP Custom"-style tools:
 *
 *   [crlf]   -> "\r\n"
 *   [cr]     -> "\r"
 *   [lf]     -> "\n"
 *   [host]   -> the real SSH host (so the request can lie about where it's
 *               going while [frontHost] is where the bytes actually land)
 *   [host_port] -> "host:port"
 *   [split]  -> a payload boundary; everything after it is sent as a second
 *               request on the same socket, after the first response is read
 *   [ua]     -> a plausible desktop User-Agent, mainly so the payload reads
 *               naturally when someone pastes one from elsewhere
 *
 * This mirrors the technique those payloads rely on (an HTTP request that
 * gets a proxy/CDN to forward the underlying TCP connection to a real
 * backend) rather than any specific app's wording - the placeholders above
 * are a generic, widely-documented convention, not copied UI text.
 */
object PayloadTemplate {

    fun expand(template: String, realHost: String, realPort: Int): List<String> {
        val hostPort = "$realHost:$realPort"
        val expanded = template
            .replace("[crlf]", "\r\n", ignoreCase = true)
            .replace("[cr]", "\r", ignoreCase = true)
            .replace("[lf]", "\n", ignoreCase = true)
            .replace("[host_port]", hostPort, ignoreCase = true)
            .replace("[host]", realHost, ignoreCase = true)
            .replace(
                "[ua]",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
                ignoreCase = true,
            )

        return splitRegex.split(expanded)
    }

    private val splitRegex = Regex("\\[split\\]", RegexOption.IGNORE_CASE)
}
