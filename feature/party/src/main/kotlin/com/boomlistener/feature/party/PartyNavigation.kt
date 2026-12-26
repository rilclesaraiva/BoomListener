// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import android.os.Build
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.boomlistener.core.common.navigateOnce
import com.boomlistener.core.designsystem.component.BoomNavScreen
import com.boomlistener.data.library.LibraryData
import com.boomlistener.data.party.PartyData
import com.boomlistener.data.party.PartyPrefs
import com.boomlistener.data.party.PartyTrack
import com.boomlistener.data.profile.ProfileData
import kotlinx.coroutines.flow.StateFlow

const val PARTY_ROUTE = "party"

fun NavController.navigateToParty() = navigateOnce(PARTY_ROUTE) { launchSingleTop = true }

/**
 * [invite] é o código de um link ou QR que a pessoa abriu fora do app (ou `null`); a tela entra na sala e avisa por
 * [onInviteHandled].
 */
fun NavGraphBuilder.partyScreen(onBack: () -> Unit, invite: StateFlow<String?>, onInviteHandled: () -> Unit) {
    composable(PARTY_ROUTE) {
        val viewModel = rememberPartyViewModel()
        val pending by invite.collectAsStateWithLifecycle()
        LaunchedEffect(pending) {
            pending?.let { viewModel.joinFromInvite(it); onInviteHandled() }
        }
        BoomNavScreen(this) {
            PartyScreen(viewModel = viewModel, onBack = onBack)
        }
    }
}

@androidx.compose.runtime.Composable
private fun rememberPartyViewModel(): PartyViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        val library = LibraryData.repository(context)
        PartyViewModel(
            engine = PartyData.engine(context),
            defaultName = Build.MODEL.orEmpty(),
            profileName = { ProfileData.repository(context).profile.value.name },
            autoAccept = { PartyPrefs.autoAccept(context).value },
            prepare = {
                // As capas das minhas músicas que a sala pedir (pequenas, para o player de todos).
                PartyData.setCoverReader { uri -> library.loadArtwork(uri, COVER_SIZE_PX)?.toSmallJpeg() }
                // A foto de perfil (se a pessoa tem uma) vai sempre à sala, para a bolinha dela; sem foto, a inicial.
                PartyData.setPhotoReader {
                    ProfileData.repository(context).image(com.boomlistener.data.profile.ProfileImage.Avatar)?.let(::toPhotoJpeg)
                }
                PartyData.setTracks(
                    library.getTracks().map { PartyTrack(it.uri, it.title, it.artist.orEmpty(), it.album.orEmpty(), it.durationMs) },
                )
            },
        )
    }
}

/** Lado da foto de perfil mandada à sala (a bolinha é pequena). */
private const val PHOTO_SIZE_PX = 128

/** A foto de perfil reduzida (quadrada, JPEG) para caber numa mensagem da sala; `null` se não dá para ler. */
private fun toPhotoJpeg(bytes: ByteArray): ByteArray? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val sample = (minOf(bounds.outWidth, bounds.outHeight) / PHOTO_SIZE_PX).coerceAtLeast(1)
    val decoded = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val side = minOf(decoded.width, decoded.height)
    val square = android.graphics.Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
    val small = android.graphics.Bitmap.createScaledBitmap(square, PHOTO_SIZE_PX, PHOTO_SIZE_PX, true)
    for (quality in intArrayOf(80, 60, 40)) {
        val out = java.io.ByteArrayOutputStream()
        small.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out)
        if (out.size() <= com.boomlistener.data.party.MAX_PHOTO_BYTES * 3 / 4) return out.toByteArray()
    }
    return null
}

/** Lado da capa mandada à sala: pequena, para caber numa mensagem e abrir logo. */
private const val COVER_SIZE_PX = 256

/** JPEG da capa dentro do limite de uma mensagem da sala. */
private fun android.graphics.Bitmap.toSmallJpeg(): ByteArray? {
    for (quality in intArrayOf(75, 55, 35)) {
        val out = java.io.ByteArrayOutputStream()
        compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out)
        if (out.size() <= com.boomlistener.data.party.MAX_COVER_BYTES * 3 / 4) return out.toByteArray() // base64 incha ~33%
    }
    return null
}
