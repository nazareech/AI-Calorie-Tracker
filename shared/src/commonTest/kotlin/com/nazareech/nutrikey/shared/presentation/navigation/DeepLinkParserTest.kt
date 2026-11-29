package com.nazareech.nutrikey.shared.presentation.navigation

import com.nazareech.nutrikey.shared.core.crypto.Bech32
import com.nazareech.nutrikey.shared.core.crypto.HexCodec
import com.nazareech.nutrikey.shared.core.crypto.Secp256k1
import com.nazareech.nutrikey.shared.domain.friends.FriendIdentityManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class DeepLinkParserTest {

    @Test
    fun parsesAllFiveSupportedRoutesAndQueryModes() {
        assertEquals(AppDeepLink.Dashboard, DeepLinkParser.parse("nutrikey://dashboard"))
        assertEquals(AppDeepLink.Dashboard, DeepLinkParser.parse("NUTRIKEY://DASHBOARD/"))

        assertEquals(
            AppDeepLink.AddMeal(AddMealLaunchMode.PHOTO),
            DeepLinkParser.parse("nutrikey://add-meal"),
        )
        assertEquals(
            AppDeepLink.AddMeal(AddMealLaunchMode.PHOTO),
            DeepLinkParser.parse("nutrikey://add-meal?mode=photo"),
        )
        assertEquals(
            AppDeepLink.AddMeal(AddMealLaunchMode.TEXT),
            DeepLinkParser.parse("nutrikey://add-meal?mode=text"),
        )
        assertEquals(
            AppDeepLink.AddMeal(AddMealLaunchMode.BARCODE),
            DeepLinkParser.parse("nutrikey://add-meal?mode=barcode"),
        )
        assertEquals(
            AppDeepLink.AddMeal(AddMealLaunchMode.MANUAL),
            DeepLinkParser.parse("nutrikey://add-meal?mode=manual"),
        )

        assertEquals(
            AppDeepLink.UpdateProgress,
            DeepLinkParser.parse("nutrikey://update-progress"),
        )

        assertEquals(
            AppDeepLink.WeeklyReportGenerate,
            DeepLinkParser.parse("nutrikey://weekly-report/generate"),
        )
        assertEquals(
            AppDeepLink.WeeklyReportGenerate,
            DeepLinkParser.parse("nutrikey://weekly-report/generate/"),
        )

        val pubBytes = Secp256k1.derivePublicKeyXOnly(Secp256k1.generatePrivateKey())
        val pubHex = HexCodec.encode(pubBytes)
        val inviteLink = FriendIdentityManager.buildInviteLink(pubHex, "Олег")
        val parsedInvite = assertIs<AppDeepLink.FriendInvite>(DeepLinkParser.parse(inviteLink))
        assertEquals(pubHex, parsedInvite.publicKeyHex)
        assertEquals("Олег", parsedInvite.displayName)

        // Also supports npub + legacy `pub=` query parameter
        val npub = Bech32.encodeNpub(pubBytes)
        val parsedNpubInvite = assertIs<AppDeepLink.FriendInvite>(
            DeepLinkParser.parse("nutrikey://friend?pub=$npub&name=Anna"),
        )
        assertEquals(pubHex, parsedNpubInvite.publicKeyHex)
        assertEquals("Anna", parsedNpubInvite.displayName)
    }

    @Test
    fun rejectsUnknownSchemesHostsPathsInvalidModesAndMalformedFriendLinks() {
        assertNull(DeepLinkParser.parse(""))
        assertNull(DeepLinkParser.parse("not-a-uri"))
        assertNull(DeepLinkParser.parse("https://nutrikey.app/dashboard"))
        assertNull(DeepLinkParser.parse("http://dashboard"))
        assertNull(DeepLinkParser.parse("nutrikey://unknown-route"))
        assertNull(DeepLinkParser.parse("nutrikey://dashboard/extra"))
        assertNull(DeepLinkParser.parse("nutrikey://add-meal?mode=voice"))
        assertNull(DeepLinkParser.parse("nutrikey://weekly-report"))
        assertNull(DeepLinkParser.parse("nutrikey://weekly-report/unknown"))
        assertNull(DeepLinkParser.parse("nutrikey://friend?pubkey=deadbeef&name=Bob"))
        assertNull(DeepLinkParser.parse("nutrikey://friend?name=Bob"))
    }
}
