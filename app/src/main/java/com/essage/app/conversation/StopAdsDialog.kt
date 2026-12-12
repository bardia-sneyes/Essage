package com.essage.app.conversation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.TelephonyManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.app.ui.EssageDialog
import com.essage.app.util.copyPlain
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.intelligence.StopAds

/** Always asked first: the reply is a real SMS, and turning ads off at the operator covers every line. */
@Composable
internal fun StopAdsDialog(address: String, onReply: () -> Unit, onOperator: () -> Unit, onDismiss: () -> Unit) {
    EssageDialog(
        title = stringResource(R.string.stop_ads_title),
        message = stringResource(R.string.stop_ads_message, StopAds.REPLY, address, StopAds.OPERATOR_CODE),
        onDismiss = onDismiss,
    ) {
        EssageButton(text = stringResource(R.string.stop_ads_operator, StopAds.OPERATOR_CODE), style = EssageButtonStyle.Outline, onClick = onOperator)
        EssageButton(text = stringResource(R.string.shell_not_now), style = EssageButtonStyle.Outline, onClick = onDismiss)
        EssageButton(text = stringResource(R.string.stop_ads_send, StopAds.REPLY), onClick = onReply)
    }
}

/** Opens the dialler with the operators' "no ads" code typed in; the user still presses call. */
internal fun dialOperatorAdsCode(context: Context) {
    try {
        // fromParts, not a parsed "tel:*800#": the # would be cut off as a fragment.
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", StopAds.OPERATOR_CODE, null)))
    } catch (_: ActivityNotFoundException) {
        copyPlain(context, StopAds.OPERATOR_CODE, label = "code")
    }
}

/** Whether the operators' code means anything here: an Iranian SIM, or no SIM to ask and the app in Persian. */
internal fun hasOperatorAdsCode(context: Context): Boolean {
    val sim = context.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty()
    return if (sim.isNotEmpty()) sim.equals("ir", ignoreCase = true) else context.resources.configuration.locales[0].language == "fa"
}
