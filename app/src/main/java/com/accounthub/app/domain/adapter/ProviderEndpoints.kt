package com.accounthub.app.domain.adapter

import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.util.isValidHeaderSecret
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

private val apiVersion = Regex("v[0-9]+(?:beta[0-9]*|alpha[0-9]*)?")

internal fun providerBase(value: String): HttpUrl {
    val url = value.toHttpUrl()
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
    val segments = url.pathSegments.filter(String::isNotEmpty)
    return url.newBuilder().encodedPath("/").apply { segments.forEach(::addPathSegment) }.build()
}

internal fun providerApiRoot(base: HttpUrl, route: RelayRoute): HttpUrl.Builder {
    val segments = base.pathSegments.filter(String::isNotEmpty)
    val last = segments.lastOrNull().orEmpty()
    val updated = when {
        route != RelayRoute.GEMINI && (last.startsWith("v1beta") || last.startsWith("v1alpha")) ->
            segments.dropLast(1) + "v1"
        route == RelayRoute.GEMINI && last == "v1" && !base.host.equals("generativelanguage.googleapis.com", ignoreCase = true) ->
            segments.dropLast(1) + "v1beta"
        apiVersion.matches(last) -> segments
        else -> segments + if (route == RelayRoute.GEMINI) "v1beta" else "v1"
    }
    return base.newBuilder().encodedPath("/").apply {
        updated.forEach(::addPathSegment)
    }
}

internal fun Request.Builder.providerKey(route: RelayRoute, secret: String): Request.Builder = apply {
    require(isValidHeaderSecret(secret)) { "API Key 包含非法字符或换行，请在编辑账号中重新粘贴" }
    when (route) {
        RelayRoute.CHAT, RelayRoute.RESPONSES -> header("Authorization", "Bearer $secret")
        RelayRoute.MESSAGES -> {
            header("x-api-key", secret)
            header("anthropic-version", "2023-06-01")
        }
        RelayRoute.GEMINI -> header("x-goog-api-key", secret)
    }
}
