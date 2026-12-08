package com.dc.skills;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkillCatalogTest {
    @Test
    void listsMetadataAndLoadsTrustedSkill() throws Exception {
        SkillCatalog catalog = new SkillCatalog();
        assertThat(catalog.list()).hasSize(1);
        assertThat(catalog.load("jvm-review")).contains("只读诊断");
    }

    @Test
    void rejectsUnknownPath() {
        assertThatThrownBy(() -> new SkillCatalog().load("../application"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
