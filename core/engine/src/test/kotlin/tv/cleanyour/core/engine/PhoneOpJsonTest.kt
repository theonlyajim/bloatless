package tv.cleanyour.core.engine

import tv.cleanyour.core.model.AppOpMode
import tv.cleanyour.core.model.AppOpName
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import kotlin.test.Test
import kotlin.test.assertEquals

// RFC-PHONE-1: the phone ops survive the plan store and the journal.
class PhoneOpJsonTest {
    @Test fun phoneOpsRoundTrip() {
        val pkg = PackageName("com.puzzle.jewel.block")
        for (op in listOf(Op.SetAppOp(pkg, AppOpName.REQUEST_INSTALL_PACKAGES, AppOpMode.DENY), Op.RemoveUserApp(pkg)))
            assertEquals(op, OpJson.decode(OpJson.encode(op)))
    }
}
