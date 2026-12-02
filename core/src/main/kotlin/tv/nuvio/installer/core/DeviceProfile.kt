// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import java.util.Base64

/**
 * Samsung's device profile: an XML file that registers a certificate on a TV. TVs up to Tizen 4.0
 * refuse every package (118012) until it is uploaded to them, which Tizen Studio calls "Permit to
 * install applications"; newer TVs find the permission in the signed package. Kept in
 * [SigningIdentity.distributorXML]. Up to 1.6.1 that field held the distributor certificate instead.
 */
object DeviceProfile {
    /** The profile in [identity], or null when it has none. */
    fun of(identity: SigningIdentity): String? =
        runCatching { String(Base64.getDecoder().decode(identity.distributorXML), Charsets.UTF_8) }.getOrNull()?.takeIf(::isProfile)

    /** True for the profile's XML; false for a certificate or a web page with an error. */
    fun isProfile(text: String): Boolean {
        val start = text.trimStart().removePrefix("\uFEFF").take(20).lowercase()
        return start.startsWith("<") && !start.startsWith("<html") && !start.startsWith("<!doctype html")
    }

    fun encode(profile: String?): String = profile?.let { Base64.getEncoder().encodeToString(it.toByteArray()) }.orEmpty()

    /** True when a TV on Tizen [version] is known to need the profile. */
    fun required(version: String): Boolean = TizenInstaller.compareVersions(version, "4.0")?.let { it <= 0 } ?: false

    /** True when the profile should be uploaded: also when the version is unknown, as it does no harm. */
    fun shouldUpload(version: String): Boolean = TizenInstaller.compareVersions(version, "4.0")?.let { it <= 0 } ?: true
}
