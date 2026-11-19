package com.presenterpal.app.widgets.laser

import kotlin.test.*

class PointerSessionTest {
    @Test fun changingToolsOrWidgetsLeavesOnlyOneOwnerAndOldDisposalCannotClearTheNewOwner() {
        val session = PointerSession()
        val first = Any()
        val second = Any()
        session.laser(first, true)
        session.pen(second, true)
        assertNull(session.laserOwner)
        session.release(first)
        assertSame(second, session.penOwner)
        session.laser(first, true)
        assertNull(session.penOwner)
        assertSame(first, session.laserOwner)
        session.release(first)
        assertNull(session.laserOwner)
    }
}
