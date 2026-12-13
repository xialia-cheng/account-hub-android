package com.accounthub.app.domain.channel

import com.accounthub.app.domain.model.Credentials

/**
 * 一次订阅通道登录的进行态。
 *
 * 三种流程的用户可见步骤不同，但都收敛到这里，界面只按 [kind] 分支渲染。
 */
sealed interface ChannelSignIn {
    /** 还没有发起。 */
    data object Idle : ChannelSignIn

    /** PKCE：把 [authorizationUrl] 给用户打开，等他把回调地址粘回来。 */
    data class AwaitingCode(
        val authorizationUrl: String,
        val state: String,
        val verifier: String,
    ) : ChannelSignIn

    /** 设备码：把 [userCode] + [verificationUri] 给用户，App 同时轮询。 */
    data class AwaitingDevice(
        val challenge: DeviceCodeChallenge,
        /** 用当前 challenge 反推通道，轮询时要用。 */
        val channel: Channel,
    ) : ChannelSignIn

    /**
     * 轮询式 PKCE：把 [authorizationUrl] 给用户打开，App 自己轮询直到授权完成，
     * 用户不需要粘任何东西。
     */
    data class AwaitingPoll(
        val authorizationUrl: String,
        val nonce: String,
        val verifier: String,
        val channel: Channel,
    ) : ChannelSignIn

    /** 手填 token。 */
    data class AwaitingToken(val label: String) : ChannelSignIn

    data object Starting : ChannelSignIn

    data class Done(val expiresAtEpochMs: Long?, val verification: Verification) : ChannelSignIn

    sealed interface Verification {
        data object Pending : Verification
        data object NeedsModel : Verification
        data object Checking : Verification
        data object Passed : Verification
        data class Failed(val reason: String) : Verification
    }

    data class Failed(val reason: String) : ChannelSignIn
}

/**
 * 按通道挑出该用的登录流程，并给出第一步。
 *
 * 调用方负责把返回的 token 写进 [Credentials]；这里只管"怎么拿"。
 */
class ChannelSignInFlow(private val auth: ChannelAuth) {

    suspend fun begin(channel: Channel, region: String? = null): ChannelSignIn = when (val spec = channel.oauth) {
        is OAuthSpec.PkceLoopback -> {
            val verifier = DeviceIdentity.codeVerifier()
            val state = DeviceIdentity.state()
            ChannelSignIn.AwaitingCode(
                authorizationUrl = auth.authorizationUrl(channel, state, verifier),
                state = state,
                verifier = verifier,
            )
        }
        is OAuthSpec.DeviceCode -> ChannelSignIn.AwaitingDevice(
            challenge = auth.requestDeviceCode(channel),
            channel = channel,
        )
        is OAuthSpec.PkcePoll -> {
            val verifier = DeviceIdentity.codeVerifier()
            val nonce = DeviceIdentity.state()
            ChannelSignIn.AwaitingPoll(
                authorizationUrl = auth.authorizationUrl(channel, nonce, verifier, region),
                nonce = nonce,
                verifier = verifier,
                channel = channel,
            )
        }
        is OAuthSpec.ManualToken -> ChannelSignIn.AwaitingToken(spec.tokenLabel)
    }

    /** PKCE 收尾：校验 state、换 token。 */
    suspend fun finishPkce(channel: Channel, pending: ChannelSignIn.AwaitingCode, raw: String): ChannelTokens {
        val code = auth.extractCallbackCode(channel, raw, pending.state)
        return auth.exchangeCode(channel, code, pending.verifier)
    }

    /**
     * Copilot 的 device flow 换到的是 GitHub token，还得再换一次 Copilot 会话 token。
     * 其它通道直接用。
     */
    suspend fun normalize(channel: Channel, tokens: ChannelTokens): ChannelTokens =
        if (channel == Channel.COPILOT && tokens.accessToken.isNotBlank()) {
            try {
                auth.exchangeCopilotSession(tokens.accessToken)
            } catch (error: ChannelAuthException) {
                throw ChannelAuthException("GitHub 已授权，Copilot 会话换取失败（HTTP ${error.statusCode}）", error.statusCode)
            }
        } else {
            tokens
        }

    /** 把 token 落成可以存进 Credentials 的四个字段。 */
    fun credentials(tokens: ChannelTokens, region: String? = null): Credentials = Credentials(
        channelAccessToken = tokens.accessToken,
        channelRefreshToken = tokens.refreshToken,
        channelExpiresAt = tokens.expiresAtEpochMs,
        channelRegion = region,
    )
}
