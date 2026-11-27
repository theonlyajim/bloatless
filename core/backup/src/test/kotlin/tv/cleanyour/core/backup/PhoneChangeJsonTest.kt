package tv.cleanyour.core.backup

import tv.cleanyour.core.model.AppOpMode
import tv.cleanyour.core.model.AppOpName
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import kotlin.test.Test
import kotlin.test.assertEquals

// RFC-PHONE-1: the phone ops survive the change records and restore files.
class PhoneChangeJsonTest {
    @Test fun phoneOpsRoundTrip() {
        val pkg = PackageName("com.puzzle.jewel.block")
        for (op in listOf(Op.SetAppOp(pkg, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE), Op.RemoveUserApp(pkg)))
            assertEquals(op, ChangeJson.decodeOp(ChangeJson.op(op)))
    }
}
