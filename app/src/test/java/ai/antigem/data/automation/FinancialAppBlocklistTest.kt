package ai.antigem.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FinancialAppBlocklistTest {
    @Test
    fun blocksKnownPaymentAndBankingPackages() {
        assertEquals("com.phonepe.app", FinancialAppBlocklist.blockedPackage("com.phonepe.app"))
        assertEquals("com.csam.icici.bank.imobile", FinancialAppBlocklist.blockedPackage("com.csam.icici.bank.imobile"))
        assertEquals("com.example.wallet", FinancialAppBlocklist.blockedPackage("com.example.wallet"))
        assertEquals("com.example.upi", FinancialAppBlocklist.blockedPackage("com.example.upi"))
        assertEquals("com.example.mybankingapp", FinancialAppBlocklist.blockedPackage("com.example.mybankingapp"))
        assertEquals("com.sbi.sbifreedomplus", FinancialAppBlocklist.blockedPackage("com.sbi.SBIFreedomPlus"))
    }

    @Test
    fun doesNotBlockUnrelatedPackagesOrMissingPackageNames() {
        assertNull(FinancialAppBlocklist.blockedPackage("com.example.shopping"))
        assertNull(FinancialAppBlocklist.blockedPackage(null))
        assertNull(FinancialAppBlocklist.blockedPackage(" "))
    }

    @Test
    fun recognizesSystemOverlaysWithoutTreatingThemAsForegroundApps() {
        assertEquals(true, FinancialAppBlocklist.isOverlayPackage("com.android.systemui"))
        assertEquals(false, FinancialAppBlocklist.isOverlayPackage("com.example.shopping"))
    }
}
