package com.xdp.inv.migrate.policy;


import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationKeyPolicyTest {

    @Test
    void onlyThreeStandardizedMigrationKeysAreAllowed() {
        assertThat(MigrationKeyPolicy.allowedKeys())
                .isEqualTo(Set.of("hieuboy", "vip.hieuboy", "zimji"));
        assertThat(MigrationKeyPolicy.isAllowed("hieuboy")).isTrue();
        assertThat(MigrationKeyPolicy.isAllowed(" vip.hieuboy ")).isTrue();
        assertThat(MigrationKeyPolicy.isAllowed("zimji")).isTrue();

        assertThat(MigrationKeyPolicy.isAllowed("hieuboyfc")).isFalse();
        assertThat(MigrationKeyPolicy.isAllowed("hieutocdai")).isFalse();
        assertThat(MigrationKeyPolicy.isAllowed(null)).isFalse();
        assertThat(MigrationKeyPolicy.isAllowed("HIEUBOY")).isFalse();
    }
}
