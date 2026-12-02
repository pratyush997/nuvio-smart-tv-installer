// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceProfileTest {
    private val profile = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><profile/>"
    private val pem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----"

    @Test
    fun onlyTizen4AndOlderNeedIt() {
        for (old in listOf("4.0", "4.0.0", "3.0", "2.4")) assertTrue(DeviceProfile.required(old) && DeviceProfile.shouldUpload(old), old)
        for (new in listOf("5.0", "5.5", "9.0", "10.0")) assertFalse(DeviceProfile.required(new) || DeviceProfile.shouldUpload(new), new)
        // Unknown: uploaded to be safe, but never a reason to renew a certificate.
        assertTrue(DeviceProfile.shouldUpload(""))
        assertFalse(DeviceProfile.required(""))
    }

    @Test
    fun aCertificateOrAWebPageIsNotAProfile() {
        assertTrue(DeviceProfile.isProfile("\n  $profile"))
        for (other in listOf(pem, "", "{\"error\":1}", "<html><body>503</body></html>", "<!DOCTYPE html><html/>")) assertFalse(DeviceProfile.isProfile(other), other)
    }

    @Test
    fun identitiesSavedBeforeHaveNone() {
        val identity = TestCerts.identity()
        assertEquals(profile, DeviceProfile.of(identity.copy(distributorXML = DeviceProfile.encode(profile))))
        assertNull(DeviceProfile.of(identity.copy(distributorXML = DeviceProfile.encode(pem))))
        assertNull(DeviceProfile.of(identity.copy(distributorXML = "")))
        assertNull(DeviceProfile.of(identity.copy(distributorXML = "not base64!")))
        assertEquals("", DeviceProfile.encode(null))
    }
}
