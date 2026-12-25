package ai.antigem.data.automation

internal object FinancialAppBlocklist {
    private val overlayPackages = setOf(
        "com.android.systemui",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.swiftkey.swiftkeyconfigurator"
    )

    private val packageNames = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.paypal.android.p2pmobile",
        "com.sbi.SBIFreedomPlus",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.hdfc.bank",
        "com.kotak.mobilebanking",
        "com.idfcfirstbank.optimus",
        "com.canarabank.mobility",
        "com.fss.pnbpsp",
        "com.bankofbaroda.mconnect",
        "com.unionbank.mBanking",
        "com.chase.sig.android",
        "com.wf.wellsfargomobile",
        "com.infonow.bofa",
        "com.usbank.mobilebanking",
        "com.citi.citimobile",
        "com.barclays.android.barclaysmobilebanking",
        "com.lloydsbanking.mobilebanking",
        "com.hsbc.hsbcukmobilebanking",
        "com.revolut.revolut",
        "com.monzo",
        "com.starlingbank.android"
    ).map { it.lowercase() }.toSet()

    private val financialPackageMarkers = listOf(
        "bank", "upi", "pay", "wallet", "finance", "paisa", "bhim", "npci", "gpay",
        "phonepe", "paytm", "cashapp", "venmo", "paypal", "revolut", "monzo", "starling"
    )

    fun blockedPackage(packageName: String?): String? {
        val normalized = packageName?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: return null
        return normalized.takeIf {
            normalized in packageNames || financialPackageMarkers.any { marker -> normalized.contains(marker) }
        }
    }

    fun isOverlayPackage(packageName: String?): Boolean =
        packageName?.trim()?.lowercase()?.let { it in overlayPackages } == true
}
