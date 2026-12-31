package com.example.restservice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QuantityGuardTests {
  @Test
  void supportsAliasesAndThousandsSeparators() {
    assertTrue(QuantityGuard.supportsAnswer("测试2500次，平均17毫秒。", "2,500 trials at 17 ms."));
    assertTrue(QuantityGuard.supportsAnswer("频率是2.4兆赫。", "Frequency 2.4 MHz."));
    assertTrue(QuantityGuard.supportsAnswer("节省15%。", "A 15 percent saving."));
    assertTrue(QuantityGuard.supportsQuestion("设备重多少千克？", "Its mass was 3 kg."));
  }

  @Test
  void checksPairsInsteadOfJustLookingForBothNumbers() {
    assertFalse(QuantityGuard.supportsAnswer("增益12 dB。", "12 trials at 5 dB."));
    assertFalse(QuantityGuard.supportsAnswer("时延有42毫秒。", "42 samples at 3 ms."));
    assertFalse(QuantityGuard.supportsAnswer("错误率12%。", "12 errors."));
    assertFalse(QuantityGuard.supportsQuestion("设备重多少千克？", "16 cores per device."));
    assertFalse(QuantityGuard.supportsQuestion("电压是多少伏？", "Power 5 W."));
  }

  @Test
  void checksSignsDecimalPointsAndWholeNumbers() {
    assertTrue(QuantityGuard.supportsAnswer("信号为-30 dBm。", "Power −30 dBm."));
    assertFalse(QuantityGuard.supportsAnswer("信号为30 dBm。", "Power −30 dBm."));
    assertFalse(QuantityGuard.supportsAnswer("共20次", "120 measurements"));
    assertFalse(QuantityGuard.supportsAnswer("共500次", "2,500 measurements"));
    assertFalse(QuantityGuard.supportsAnswer("增益1.2 dB", "Gain 1.25 dB"));
  }

  @Test
  void nonMeasurementQuestionsStillWork() {
    assertTrue(QuantityGuard.supportsQuestion("精度上升了多少？", "Accuracy increased."));
    assertTrue(QuantityGuard.supportsQuestion("主频是多少？", "2.1 GHz"));
    assertTrue(QuantityGuard.supportsAnswer("采用多载波调制。", "Multi-carrier modulation."));
  }
}
