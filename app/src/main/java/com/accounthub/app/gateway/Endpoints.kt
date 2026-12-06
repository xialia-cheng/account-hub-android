package com.accounthub.app.gateway

import com.accounthub.app.domain.model.RelayRoute
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

internal fun apiEndpoint(base: String, route: RelayRoute, model: String, stream: Boolean): HttpUrl {
    val url = base.toHttpUrl()
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
    val segments = url.pathSegments.filter(String::isNotEmpty)
    val explicitlyVersioned = segments.lastOrNull()?.matches(Regex("v[0-9]+(?:beta[0-9]*|alpha[0-9]*)?")) == true
    val builder = url.newBuilder().encodedPath("/")
    segments.forEach(builder::addPathSegment)
    when (route) {
        RelayRoute.CHAT -> {
            if (!explicitlyVersioned) builder.addPathSegment("v1")
            builder.addPathSegments("chat/completions")
        }
        RelayRoute.RESPONSES -> {
            if (!explicitlyVersioned) builder.addPathSegment("v1")
            builder.addPathSegment("responses")
        }
        RelayRoute.MESSAGES -> {
            if (!explicitlyVersioned) builder.addPathSegment("v1")
            builder.addPathSegment("messages")
        }
        RelayRoute.GEMINI -> {
            if (!explicitlyVersioned) builder.addPathSegment("v1beta")
            builder.addPathSegment("models")
            builder.addPathSegment(model + if (stream) ":streamGenerateContent" else ":generateContent")
            if (stream) builder.addQueryParameter("alt", "sse")
        }
    }
    return builder.build()
}
