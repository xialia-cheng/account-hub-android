package com.accounthub.app.gateway

import com.accounthub.app.domain.adapter.providerApiRoot
import com.accounthub.app.domain.adapter.providerBase
import com.accounthub.app.domain.model.RelayRoute
import okhttp3.HttpUrl

internal fun apiEndpoint(base: String, route: RelayRoute, model: String, stream: Boolean): HttpUrl {
    val builder = providerApiRoot(providerBase(base), route)
    when (route) {
        RelayRoute.CHAT -> builder.addPathSegments("chat/completions")
        RelayRoute.RESPONSES -> builder.addPathSegment("responses")
        RelayRoute.MESSAGES -> builder.addPathSegment("messages")
        RelayRoute.GEMINI -> {
            builder.addPathSegment("models")
            builder.addPathSegment(model + if (stream) ":streamGenerateContent" else ":generateContent")
            if (stream) builder.addQueryParameter("alt", "sse")
        }
    }
    return builder.build()
}
