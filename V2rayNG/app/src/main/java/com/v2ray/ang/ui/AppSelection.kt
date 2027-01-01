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

    /** 列表里的全勾上；本来就全勾着的，全部取消 */
    fun selectAll(currentSelection: Set<String>, packageNames: Collection<String>): Set<String> =
        if (packageNames.all { it in currentSelection }) currentSelection - packageNames.toSet() else currentSelection + packageNames

    /** “勾选的不走线路”下，这一下会把列表里的软件全勾上（原来没全勾）：所有软件都不走线路了，要先问一句 */
    fun allWouldGoDirect(bypassApps: Boolean, before: Set<String>, after: Set<String>, packageNames: Collection<String>): Boolean =
        bypassApps && packageNames.size > 1 && after.containsAll(packageNames) && !before.containsAll(packageNames)

    fun invert(currentSelection: Set<String>, packageNames: Collection<String>): Set<String> {
        return currentSelection.toMutableSet().apply {
            packageNames.forEach { packageName ->
                if (!add(packageName)) {
                    remove(packageName)
                }
            }
        }
    }
}
