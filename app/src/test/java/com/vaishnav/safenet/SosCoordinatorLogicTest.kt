package com.vaishnav.safenet
import com.vaishnav.safenet.domain.SosCoordinatorLogic
import org.junit.Assert.*
import org.junit.Test
class SosCoordinatorLogicTest {
 @Test fun allRealTriggersUnified() {
  listOf("triple_tap","voice","quick_settings_tile","home_widget","fall")
   .forEach { assertTrue(it, SosCoordinatorLogic.isRealSosTrigger(it)) }
  assertFalse(SosCoordinatorLogic.isRealSosTrigger("practice"))
 }
 @Test fun ackRaceStopsNextGuardian() {
  assertTrue(SosCoordinatorLogic.mayContactNextGuardian(false,false))
  assertFalse(SosCoordinatorLogic.mayContactNextGuardian(true,false))
  assertFalse(SosCoordinatorLogic.mayContactNextGuardian(false,true))
  assertTrue(SosCoordinatorLogic.stopReason(true,false).contains("cannot confirm"))
 }
 @Test fun honestWording() {
  assertTrue(SosCoordinatorLogic.ackWording("Mummy").contains("on this phone"))
  assertTrue(SosCoordinatorLogic.ackWording("Mummy").contains("does not"))
  assertTrue(SosCoordinatorLogic.tileFailureLine().contains("No alert was sent"))
  assertTrue(SosCoordinatorLogic.widgetFailureLine().contains("No alert was sent"))
 }
}
