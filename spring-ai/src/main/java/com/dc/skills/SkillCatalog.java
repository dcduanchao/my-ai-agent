package com.dc.skills;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;

/** 教学实现：显式白名单，按需读取可信的本地 Skill 指令。 */
public final class SkillCatalog {
    public record Skill(String name, String description) {}

    public List<Skill> list() {
        return List.of(new Skill("jvm-review", "解释 JVM 指标并给出只读诊断步骤"));
    }

    public String load(String name) throws IOException {
        if (!"jvm-review".equals(name)) {
            throw new IllegalArgumentException("Unknown skill");
        }
        return new ClassPathResource("skills/jvm-review/SKILL.md")
                .getContentAsString(StandardCharsets.UTF_8);
    }
}
