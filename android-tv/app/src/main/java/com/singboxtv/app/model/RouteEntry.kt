package com.singboxtv.app.model

/**
 * Одна запись списка адресов: либо домен, либо IP/CIDR.
 */
sealed class RouteEntry {
    data class Domain(val value: String) : RouteEntry()
    data class IpCidr(val value: String) : RouteEntry()

    companion object {
        fun parse(line: String): RouteEntry? {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) return null
            return if (trimmed.contains("/")) {
                RouteEntry.IpCidr(trimmed)
            } else if (trimmed.contains(".") && trimmed.substringBeforeLast('.').all { it.isDigit() } &&
                trimmed.split('.').size == 4) {
                // Looks like an IPv4 address without mask -> /32
                RouteEntry.IpCidr("$trimmed/32")
            } else if (trimmed.contains(":")) {
                RouteEntry.IpCidr("$trimmed/128")
            } else {
                RouteEntry.Domain(trimmed)
            }
        }
    }
}
