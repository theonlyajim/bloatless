package tv.cleanyour.app

import androidx.navigation3.runtime.NavKey
import tv.cleanyour.core.flows.StartDestination
import tv.cleanyour.core.model.PlanId
import tv.cleanyour.core.model.TvId
import kotlin.test.Test
import kotlin.test.assertEquals

// Bloatless 1.1.0: the start screen "What do you want to clean?" leads into today's TV Setup and TV
// Manage unchanged, and to the phone screens; an open TV run or an unfinished TV setup still start there.
class PhoneNavigationTest {
    private val id = "0123456789abcdef"

    @Test fun theAppStartsOnTheChooser() {
        assertEquals(Dest.Start, startKey(StartDestination.Welcome))
        assertEquals(Dest.Start, startKey(StartDestination.Manage(TvId(id))))
    }

    @Test fun anOpenTvRunStillStartsInSetup() {
        assertEquals(Dest.Setup(id, "01RUN0000000000000000000000"), startKey(StartDestination.ResumeRun(TvId(id), PlanId("01RUN0000000000000000000000"))))
        assertEquals(Dest.Setup(id), startKey(StartDestination.ContinueSetup(TvId(id))))
    }

    @Test fun theATvRowOpensTodaysSetup() {
        val stack = mutableListOf<NavKey>(Dest.Start)
        applyRoute(stack, "setup", noTvs = true)
        assertEquals(listOf<NavKey>(Dest.Start, Dest.Setup()), stack)
    }

    @Test fun aTvRowOpensTodaysManageAndBackReturnsToTheChooser() {
        val stack = mutableListOf<NavKey>(Dest.Start)
        applyRoute(stack, "manage/$id", noTvs = false)
        assertEquals(listOf<NavKey>(Dest.Start, Dest.Manage(id)), stack)
        applyRoute(stack, "back", noTvs = false)
        assertEquals(listOf<NavKey>(Dest.Start), stack)
    }

    @Test fun phoneRoutes() {
        val stack = mutableListOf<NavKey>(Dest.Start)
        applyRoute(stack, "phone/connect/self", noTvs = true)
        assertEquals(Dest.PhoneConnect(self = true), stack.last())
        applyRoute(stack, "phone/connect/other", noTvs = true)
        assertEquals(Dest.PhoneConnect(self = false), stack.last())
        applyRoute(stack, "phone/$id", noTvs = true)
        assertEquals(Dest.Phone(id), stack.last())
    }
}
