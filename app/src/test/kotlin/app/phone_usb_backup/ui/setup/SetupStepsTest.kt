package app.phone_usb_backup.ui.setup

import org.junit.Assert.assertEquals
import org.junit.Test

class SetupStepsTest {
    @Test
    fun backGoesOneStepBackAndSkipsFileAccessOnceGiven() {
        assertEquals(SetupStep.PERSONAL, previousStep(SetupStep.NOTIFY, hasFileAccess = true))
        assertEquals(SetupStep.FOLDERS, previousStep(SetupStep.PERSONAL, hasFileAccess = true))
        assertEquals(SetupStep.DRIVE, previousStep(SetupStep.FOLDERS, hasFileAccess = true))
        assertEquals(SetupStep.WELCOME, previousStep(SetupStep.DRIVE, hasFileAccess = true))
        assertEquals(SetupStep.FILES, previousStep(SetupStep.DRIVE, hasFileAccess = false))
        assertEquals(SetupStep.WELCOME, previousStep(SetupStep.FILES, hasFileAccess = false))
    }
}
