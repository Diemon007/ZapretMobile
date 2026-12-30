package app.zapretmobile.sstp.client.ppp.auth

import app.zapretmobile.sstp.ControlMessage
import app.zapretmobile.sstp.Result
import app.zapretmobile.sstp.SstpBridge
import app.zapretmobile.sstp.Where
import app.zapretmobile.sstp.unit.ChapChallenge
import app.zapretmobile.sstp.unit.ChapFailure
import app.zapretmobile.sstp.unit.ChapMessageFrame
import app.zapretmobile.sstp.unit.ChapResponse
import app.zapretmobile.sstp.unit.ChapSuccess

internal class ChapMSCHAPV2Client(bridge: SstpBridge) : ChapClient(bridge) {
    private val authClient = MSCHAPV2Client(bridge)

    override suspend fun responseChallenge(challenge: ChapChallenge) {
        ChapResponse().also {
            it.id = challengeID
            it.valueName = authClient.processChallenge(challenge.valueName)
            bridge.sslTerminal!!.send(it.toByteBuffer())
        }
    }

    override suspend fun processResult(result: ChapMessageFrame) {
        when (result) {
            is ChapSuccess -> {
                if (authClient.verifyAuthenticator(result.message)) {
                    authClient.prepareHlak()
                    bridge.controlMailbox.send(ControlMessage(Where.CHAP, Result.PROCEEDED))
                } else {
                    bridge.controlMailbox.send(ControlMessage(Where.MSCHAPV2, Result.ERR_VERIFICATION_FAILED))
                }
            }
            is ChapFailure -> {
                bridge.controlMailbox.send(ControlMessage(Where.MSCHAPV2, Result.ERR_AUTHENTICATION_FAILED))
            }
        }
    }
}
