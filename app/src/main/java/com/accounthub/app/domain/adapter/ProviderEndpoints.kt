package com.accounthub.app.domain.adapter

import com.accounthub.app.domain.model.RelayRoute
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

internal fun providerApiRoot(base: HttpUrl, route: RelayRoute): HttpUrl.Builder =
    base.newBuilder().apply {
        if (!apiVersion.matches(base.pathSegments.last())) {
            addPathSegment(if (route == RelayRoute.GEMINI) "v1beta" else "v1")
        }
    }

internal fun Request.Builder.providerKey(route: RelayRoute, secret: String): Request.Builder = apply {
    when (route) {
        RelayRoute.CHAT, RelayRoute.RESPONSES -> header("Authorization", "Bearer $secret")
        RelayRoute.MESSAGES -> {
            header("x-api-key", secret)
            header("anthropic-version", "2023-06-01")
        }
        RelayRoute.GEMINI -> header("x-goog-api-key", secret)
    }
}
