package ai.antigem.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxExecutionPolicyTest {
    @Test
    fun directTargetSdk28SupportsAppDataExecutionAcrossAndroidVersions() {
        for (api in listOf(24, 28, 29, 30, 34, 35, 36)) {
            assertTrue("Expected API $api with targetSdk 28 to allow app-data exec",
                TermuxExecutionPolicy.supportsAppDataExecution(targetSdk = 28, sdkInt = api))
        }
    }

    @Test
    fun playTargetSdk36AllowsLegacyAndroidAndFlagsWxOnAndroid10Plus() {
        assertTrue(TermuxExecutionPolicy.supportsAppDataExecution(targetSdk = 36, sdkInt = 28))
        for (api in listOf(29, 30, 34, 35, 36)) {
            assertFalse("Expected API $api with targetSdk 36 to enforce W^X",
                TermuxExecutionPolicy.supportsAppDataExecution(targetSdk = 36, sdkInt = api))
        }
    }
}
