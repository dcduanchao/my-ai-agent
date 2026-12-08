package com.dc.mcp.server;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class McpCalculatorTest {

    @Test
    void multiplies() {
        assertThat(new McpCalculator().multiply(6, 7)).isEqualTo(42L);
    }

    @Test
    void calculatorAvoidsIntOverflow() {
        assertThat(new McpCalculator().multiply(Integer.MAX_VALUE, 2))
                .isEqualTo(4294967294L);
    }
}
