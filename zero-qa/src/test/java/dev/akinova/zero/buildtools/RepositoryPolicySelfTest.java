package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Proves that the debt and error-catalog parsers fail on malformed input instead of skipping. */
class RepositoryPolicySelfTest {

    private static final String VALID_LEDGER =
            """
            # Structural debt ledger

            ## Open rows

            | ID | 规则 | 对象 | 原因 | owner | 创建 | 到期 | 退出条件 |
            | --- | --- | --- | --- | --- | --- | --- | --- |
            | DEBT-Z010 | ARCH-Z09 | `SomeType` | temporary adapter | platform owner | 0.10.0 | 0.11.0 | replace with value object |

            ## Closed rows

            | ID | Closed | Outcome |
            | --- | --- | --- |
            | DEBT-Z001 | 0.2.0 | Removed the override. |
            """;

    @Test
    void validTablesAreParsed() {
        List<RepositoryPolicyTest.DebtRow> open = RepositoryPolicyTest.openDebtRows(VALID_LEDGER);
        assertThat(open).hasSize(1);
        assertThat(open.get(0).id()).isEqualTo("DEBT-Z010");
        assertThat(open.get(0).object()).isEqualTo("`SomeType`");
        List<RepositoryPolicyTest.ClosedDebtRow> closed =
                RepositoryPolicyTest.closedDebtRows(VALID_LEDGER);
        assertThat(closed).hasSize(1);
        assertThat(closed.get(0).closed()).isEqualTo("0.2.0");
    }

    @Test
    void noneIsAcceptedForAnEmptyLedger() {
        String ledger = "# Debt\n\n## Open rows\n\nNone.\n\n## Closed rows\n\nNone.\n";
        assertThat(RepositoryPolicyTest.openDebtRows(ledger)).isEmpty();
        assertThat(RepositoryPolicyTest.closedDebtRows(ledger)).isEmpty();
    }

    @Test
    void malformedOpenRowFails() {
        String ledger =
                VALID_LEDGER.replace(
                        "| DEBT-Z010 | ARCH-Z09 | `SomeType` | temporary adapter | platform owner | 0.10.0 | 0.11.0 | replace with value object |",
                        "| DEBT-Z010 | ARCH-Z09 | `SomeType` | temporary adapter | platform owner | 0.10.0 | 0.11.0 |");
        assertThatThrownBy(() -> RepositoryPolicyTest.openDebtRows(ledger))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expected 8 cells");
    }

    @Test
    void wrongHeaderFails() {
        String ledger =
                VALID_LEDGER.replace(
                        "| ID | 规则 | 对象 | 原因 | owner | 创建 | 到期 | 退出条件 |",
                        "| ID | 规则 | 对象 | 原因 | owner | 创建 | 到期 |");
        assertThatThrownBy(() -> RepositoryPolicyTest.openDebtRows(ledger))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("header");
    }

    @Test
    void emptyOpenSectionWithoutNoneFails() {
        String ledger = "# Debt\n\n## Open rows\n\n## Closed rows\n\nNone.\n";
        assertThatThrownBy(() -> RepositoryPolicyTest.openDebtRows(ledger))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("None.");
    }

    @Test
    void malformedClosedRowFails() {
        String ledger =
                VALID_LEDGER.replace(
                        "| DEBT-Z001 | 0.2.0 | Removed the override. |", "| DEBT-Z001 | 0.2.0 |");
        assertThatThrownBy(() -> RepositoryPolicyTest.closedDebtRows(ledger))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expected 3 cells");
    }

    @Test
    void malformedCatalogRowFails() {
        String catalog =
                """
                # Error codes

                ## Catalog

                | Code | Status | Summary | Trigger | Fix | Test |
                | --- | --- | --- | --- | --- | --- |
                | `ZERO-1100` | active | Declaration failed | Startup | Fix it | ErrorCodeTest |
                | `ZERO-1101` | active | Duplicate route | Duplicate | Rename it |
                """;
        assertThatThrownBy(() -> RepositoryPolicyTest.catalogRows(catalog))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expected 6 cells");
    }

    @Test
    void catalogHeaderIsChecked() {
        String catalog =
                """
                # Error codes

                ## Catalog

                | Code | Status | Summary |
                | --- | --- | --- |
                | `ZERO-1100` | active | Declaration failed |
                """;
        assertThatThrownBy(() -> RepositoryPolicyTest.catalogRows(catalog))
                .isInstanceOf(AssertionError.class);
    }
}
