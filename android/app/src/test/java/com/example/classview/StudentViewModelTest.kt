package com.example.classview

import org.junit.Assert.assertEquals
import org.junit.Test

class StudentViewModelTest {
    @Test
    fun onCommand_updatesLockedAndFocusState() {
        val vm = StudentViewModel()
        assertEquals(StudentState(locked = false, focus = false), vm.state.value)

        vm.onCommand(Command.LOCK)
        assertEquals(StudentState(locked = true, focus = false), vm.state.value)

        vm.onCommand(Command.FOCUS_ON)
        assertEquals(StudentState(locked = true, focus = true), vm.state.value)

        vm.onCommand(Command.UNLOCK)
        assertEquals(StudentState(locked = false, focus = true), vm.state.value)

        vm.onCommand(Command.FOCUS_OFF)
        assertEquals(StudentState(locked = false, focus = false), vm.state.value)
    }
}
