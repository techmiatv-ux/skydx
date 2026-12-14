package com.skydx.api.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** OD-05: the default name of a Personal Workspace. */
class PersonalWorkspaceWriterTests {

    @Test
    void namesWorkspaceAfterTheUser() {
        assertThat(PersonalWorkspaceWriter.defaultWorkspaceName("  Nguyễn Văn An ")).isEqualTo("Nguyễn Văn An Personal");
    }

    @Test
    void keepsLongNamesWithinTheColumnLength() {
        String name = PersonalWorkspaceWriter.defaultWorkspaceName("x".repeat(250));

        assertThat(name).hasSize(PersonalWorkspaceWriter.NAME_MAX_LENGTH).endsWith(" Personal");
    }
}
