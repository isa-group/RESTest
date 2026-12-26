package io.restest.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProductionArchitectureTest {

    private static final String ROOT = "io.restest";

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importProductionClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
    }

    @Test
    @DisplayName("dependencies point inwards, towards restest-core (ADR-0004)")
    void dependencies_point_inwards() {
        check(ArchitectureRules.dependenciesPointInwards(ROOT));
    }

    @Test
    @DisplayName("no package depends on itself through others (ADR-0004)")
    void no_package_depends_on_itself_through_others() {
        check(ArchitectureRules.noCyclesBetweenPackages(ROOT));
    }

    @Test
    @DisplayName("only restest-spec references the swagger parser (ADR-0007)")
    void only_restest_spec_references_the_swagger_parser() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "spec", "io.swagger.."));
    }

    @Test
    @DisplayName("only restest-exec references the HTTP client (ADR-0004)")
    void only_restest_exec_references_the_http_client() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "exec", "okhttp3.."));
    }

    @Test
    @DisplayName("only restest-store references the database driver (ADR-0004)")
    void only_restest_store_references_the_database_driver() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "store", "org.sqlite.."));
    }

    // The library that turns JSON into text and back moved to restest-core when a third part of the
    // tool came to need it, and the rule moved with it rather than being dropped. It is still one
    // module's business; it is simply a different module now. See ADR-0006.
    @Test
    @DisplayName("only restest-core references the JSON library (ADR-0004)")
    void only_restest_core_references_the_json_library() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "core", "com.fasterxml.."));
    }

    // The YAML reader moved to restest-core when a third part of the tool came to need it, the
    // same way the JSON library did, and the rule moved with it rather than being dropped. It also
    // arrives through the specification parser, which is why the rule names two modules rather than
    // one: leaking it anywhere else would put a second document reader into a module that already
    // has one. See ADR-0006 and ADR-0020.
    @Test
    @DisplayName("only restest-core and restest-spec reference the YAML reader (ADR-0004)")
    void only_restest_core_and_restest_spec_reference_the_yaml_reader() {
        check(ArchitectureRules.onlyTheseModulesDependOn(ROOT, java.util.Set.of("core", "spec"),
                "org.yaml.."));
    }

    // The builder of strings that match a regular expression stays inside the module that invents
    // values, which is the only place that has a spelling rule to satisfy. It is also the one
    // library here that arrives without a module descriptor of its own, so confining it keeps that
    // to a single module's declaration rather than to the whole project's. See ADR-0022.
    @Test
    @DisplayName("only restest-gen references the regular-expression builder (ADR-0022)")
    void only_restest_gen_references_the_regular_expression_builder() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "gen", "com.github.curiousoddman.."));
    }

    // The schema validator, and the JSON library it brings with it, stay inside the module that
    // decides whether a reply matched its declared shape. tools.jackson is named as well as the
    // validator's own package because it arrives with the validator, and letting it leak would put
    // a second JSON library into modules that already have one. See ADR-0014.
    @Test
    @DisplayName("only restest-oracles references the schema validator (ADR-0014)")
    void only_restest_oracles_references_the_schema_validator() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "oracles", "com.networknt.."));
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "oracles", "tools.jackson.."));
    }

    // The command-line framework belongs to the command line, for the same reason every other
    // confinement here exists: a library that reaches into a second module is a library the whole
    // project then depends on. Nothing but restest-cli has a command line to describe, so nothing
    // but restest-cli has a reason to name it. See ADR-0004.
    @Test
    @DisplayName("only restest-cli references the command-line framework (ADR-0004)")
    void only_restest_cli_references_the_command_line_framework() {
        check(ArchitectureRules.onlyOneModuleDependsOn(ROOT, "cli", "picocli.."));
    }

    @Test
    @DisplayName("only restest-cli terminates the process (ADR-0004)")
    void only_restest_cli_terminates_the_process() {
        check(ArchitectureRules.onlyOneModuleMayTerminateTheProcess(ROOT, "cli"));
    }

    // Every number somebody decided is a setting, gathered once by the command line and handed to
    // whatever needs it. A class that asked the environment at the point of use would make that
    // value global, invisible to --print-settings and to the report, and shared between two runs in
    // the same program. See ADR-0025.
    @Test
    @DisplayName("only restest-cli reads the environment or the system properties (ADR-0025)")
    void only_restest_cli_reads_the_environment() {
        check(ArchitectureRules.onlyOneModuleReadsTheEnvironment(ROOT, "cli"));
    }

    @Test
    @DisplayName("no static mutable state anywhere (design principle 6)")
    void no_static_mutable_state() {
        check(ArchitectureRules.noStaticMutableState(ROOT));
    }

    @Test
    @DisplayName("restest-core holds no network dependency (ADR-0004)")
    void core_holds_no_network_dependency() {
        check(ArchitectureRules.moduleHoldsNoDependencyOn(
                ROOT, "core", "java.net..", "okhttp3..", "javax.net.."));
    }

    @Test
    @DisplayName("no module asks for a random generator by name (ADR-0013)")
    void no_module_asks_for_a_random_generator_by_name() {
        check(ArchitectureRules.noRandomGeneratorAskedForByName(ROOT));
    }

    private static void check(ArchRule rule) {
        rule.allowEmptyShould(true).check(productionClasses);
    }
}
