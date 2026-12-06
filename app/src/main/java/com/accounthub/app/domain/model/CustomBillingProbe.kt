package com.accounthub.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class CustomBillingProbe(
    val path: String,
    val remainingPointer: String,
    val currency: String? = null,
    val limitPointer: String? = null,
    val resetAtPointer: String? = null,
) {
    internal fun validate() {
        require(path.length in 2..512 && path.startsWith('/') && !path.endsWith('/'))
        require(
            path.drop(1).split('/').all { segment ->
                segment.matches(billingPathSegment) && segment != "." && segment != ".."
            },
        ) { "Use a root-relative billing path on the configured API host" }
        require(currency != null || limitPointer != null) { "A currency or quota limit is required" }
        require(currency == null || currency.matches(billingCurrencyCode)) { "Use a three-letter currency code" }
        require(resetAtPointer == null || limitPointer != null)
        require(listOfNotNull(remainingPointer, limitPointer, resetAtPointer).all { it.length <= 512 && billingPointer.matches(it) }) {
            "Use valid JSON pointers for the billing response fields"
        }
    }
}

private val billingPathSegment = Regex("[A-Za-z0-9_~.-]+")
private val billingCurrencyCode = Regex("[A-Z]{3}")
private val billingPointer = Regex("/(?:[^~]|~[01])*")
