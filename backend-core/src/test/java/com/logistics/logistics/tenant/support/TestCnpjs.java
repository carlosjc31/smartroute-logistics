package com.logistics.logistics.tenant.support;

import java.util.concurrent.ThreadLocalRandom;

/** CNPJs sintéticos válidos para testes (nunca dados reais). */
public final class TestCnpjs {

  private TestCnpjs() {}

  public static String random() {
    StringBuilder base = new StringBuilder();
    for (int i = 0; i < 8; i++)
      base.append(ThreadLocalRandom.current().nextInt(10));
    base.append("0001");
    base.append(digit(base.toString(), new int[] {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2}));
    base.append(digit(base.toString(), new int[] {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2}));
    return base.toString();
  }

  private static int digit(String digits, int[] weights) {
    int sum = 0;
    for (int i = 0; i < weights.length; i++)
      sum += (digits.charAt(i) - '0') * weights[i];
    int rest = sum % 11;
    return rest < 2 ? 0 : 11 - rest;
  }
}
