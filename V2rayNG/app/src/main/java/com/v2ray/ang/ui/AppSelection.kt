package com.v2ray.ang.ui

/**
 * Pure selection operations shared by application-list screens.
 *
 * Keeping the calculations separate lets bulk actions build one result before it is published.
 */
internal object AppSelection {

    fun toggle(currentSelection: Set<String>, packageName: String): Set<String> =
        if (packageName in currentSelection) currentSelection - packageName else currentSelection + packageName

    /**
     * fatbee: 改了勾选之后，要不要顺手把“分应用”打开。没启用时所有软件都走线路，所以打开后不能有会员没点到的软件变成直接上网：
     * - “只有勾选的走线路”（[bypassApps] = false）：一打开，没勾的就全都直接上网，绝不自动开；
     * - “勾选的不走线路”：原来一个都没勾、现在勾上了才开，变的只有刚勾的这些。原来就留着勾选的（会员自己关掉的），
     *   一打开连那些也跟着变，不自动开；取消勾选更不开。
     */
    fun turnsOnByItself(enabled: Boolean, bypassApps: Boolean, before: Set<String>, after: Set<String>): Boolean =
        !enabled && bypassApps && before.isEmpty() && after.isNotEmpty()

    fun invert(currentSelection: Set<String>, packageNames: Collection<String>): Set<String> {
        return currentSelection.toMutableSet().apply {
            packageNames.forEach { packageName ->
                if (!add(packageName)) {
                    remove(packageName)
                }
            }
        }
    }

    /**
     * Builds the selected package set while preserving the legacy list matching behavior.
     *
     * The full list text is searched for each installed package name. This is intentionally not
     * exact line matching; changing that behavior should be handled separately.
     */
    fun fromProxyList(
        packageNames: Collection<String>,
        proxyAppList: String,
        bypassApps: Boolean,
        forceGoogleApps: Boolean
    ): Set<String> {
        return buildSet(packageNames.size) {
            packageNames.forEach { packageName ->
                val shouldProxy = shouldProxy(packageName, proxyAppList, forceGoogleApps)
                val shouldSelect = if (bypassApps) !shouldProxy else shouldProxy
                if (shouldSelect) {
                    add(packageName)
                }
            }
        }
    }

    private fun shouldProxy(packageName: String, proxyAppList: String, forceGoogleApps: Boolean): Boolean {
        if (forceGoogleApps) {
            if (packageName == "com.google.android.webview") return false
            if (packageName.startsWith("com.google")) return true
        }
        return proxyAppList.contains(packageName)
    }
}
