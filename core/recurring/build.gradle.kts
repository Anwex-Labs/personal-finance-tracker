plugins {
    id("pft.kotlin-core")
}

dependencies {
    // Ids, audit and validation errors (and AnchoredDates) live in the ledger (plan ED1), so the ledger is
    // part of this module's public API. This module does not depend on :core:budget.
    api(project(":core:ledger"))

    // The in-memory fakes and the audit matcher the ledger publishes for its dependants.
    testImplementation(testFixtures(project(":core:ledger")))
}
