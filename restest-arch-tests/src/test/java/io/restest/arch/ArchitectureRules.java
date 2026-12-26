package io.restest.arch;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.Architectures;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import java.util.List;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

final class ArchitectureRules {

    private ArchitectureRules() {
    }

    static ArchRule dependenciesPointInwards(String root) {
        LayeredArchitecture architecture = Architectures.layeredArchitecture()
                .consideringOnlyDependenciesInLayers()
                .layer("Core").definedBy(root + ".core..")
                .layer("Spec").definedBy(root + ".spec..")
                // Kept although no module holds it yet: the language of dependencies between
                // parameters will live here, and the rule is ready for it the day it does.
                .layer("Idl").definedBy(root + ".idl..")
                .layer("Gen").definedBy(root + ".gen..")
                .layer("Exec").definedBy(root + ".exec..")
                .layer("Store").definedBy(root + ".store..")
                .layer("Oracles").definedBy(root + ".oracles..")
                .layer("Report").definedBy(root + ".report..")
                .layer("Cli").definedBy(root + ".cli..")

                .whereLayer("Cli").mayNotBeAccessedByAnyLayer()
                .whereLayer("Spec").mayOnlyBeAccessedByLayers("Cli")
                .whereLayer("Idl").mayOnlyBeAccessedByLayers("Gen", "Cli")
                .whereLayer("Gen").mayOnlyBeAccessedByLayers("Cli")
                .whereLayer("Exec").mayOnlyBeAccessedByLayers("Cli")
                .whereLayer("Store").mayOnlyBeAccessedByLayers("Cli")
                .whereLayer("Oracles").mayOnlyBeAccessedByLayers("Cli")
                .whereLayer("Report").mayOnlyBeAccessedByLayers("Cli")
                .whereLayer("Core").mayOnlyBeAccessedByLayers(
                        "Spec", "Idl", "Gen", "Exec", "Store", "Oracles", "Report", "Cli");

        return architecture
                .withOptionalLayers(true)
                .ensureAllClassesAreContainedInArchitecture()
                .as("dependencies point inwards, towards " + root + ".core (ADR-0004)");
    }

    static ArchRule noCyclesBetweenPackages(String root) {
        return slices()
                .matching(root + ".(**)")
                .should().beFreeOfCycles()
                .as("no package under " + root + " depends on itself through others (ADR-0004)");
    }

    static ArchRule onlyOneModuleDependsOn(String root, String module, String forbiddenPackage) {
        return noClasses()
                .that().resideOutsideOfPackage(root + "." + module + "..")
                .and().resideInAPackage(root + "..")
                .should().dependOnClassesThat().resideInAPackage(forbiddenPackage)
                .as("only " + root + "." + module + " depends on " + forbiddenPackage
                        + " (ADR-0004)");
    }

    static ArchRule onlyTheseModulesDependOn(String root, java.util.Set<String> modules,
            String forbiddenPackage) {
        var outside = noClasses().that().resideInAPackage(root + "..");
        for (String module : modules) {
            outside = outside.and().resideOutsideOfPackage(root + "." + module + "..");
        }
        return outside
                .should().dependOnClassesThat().resideInAPackage(forbiddenPackage)
                .as("only " + modules.stream().sorted().map(module -> root + "." + module)
                        .collect(java.util.stream.Collectors.joining(" and "))
                        + " depend on " + forbiddenPackage + " (ADR-0004)");
    }

    static ArchRule onlyOneModuleMayTerminateTheProcess(String root, String module) {
        return noClasses()
                .that().resideOutsideOfPackage(root + "." + module + "..")
                .and().resideInAPackage(root + "..")
                .should(TERMINATE_THE_PROCESS)
                .as("only " + root + "." + module + " terminates the process (ADR-0004)");
    }

    private static final ArchCondition<JavaClass> TERMINATE_THE_PROCESS =
            new ArchCondition<>("terminate the process") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    List<JavaAccess<?>> accesses = Stream.<JavaAccess<?>>concat(
                                    item.getMethodCallsFromSelf().stream(),
                                    item.getMethodReferencesFromSelf().stream())
                            .toList();
                    boolean holdsOwnProcessHandle = accesses.stream()
                            .anyMatch(ArchitectureRules::takesThisProcessHandle);

                    accesses.stream()
                            .filter(access -> endsTheProcess(access, holdsOwnProcessHandle))
                            .forEach(access -> events.add(SimpleConditionEvent.satisfied(
                                    access, access.getDescription())));
                }
            };

    private static boolean endsTheProcess(JavaAccess<?> access, boolean holdsOwnProcessHandle) {
        String owner = access.getTargetOwner().getName();
        String method = access.getName();
        boolean onSystem = System.class.getName().equals(owner) && "exit".equals(method);
        boolean onRuntime = Runtime.class.getName().equals(owner)
                && ("exit".equals(method) || "halt".equals(method));
        boolean onProcessHandle = holdsOwnProcessHandle
                && ProcessHandle.class.getName().equals(owner)
                && ("destroy".equals(method) || "destroyForcibly".equals(method));
        return onSystem || onRuntime || onProcessHandle;
    }

    private static boolean takesThisProcessHandle(JavaAccess<?> access) {
        return ProcessHandle.class.getName().equals(access.getTargetOwner().getName())
                && "current".equals(access.getName());
    }

    static ArchRule noStaticMutableState(String root) {
        return fields()
                .that().areStatic()
                .and().doNotHaveModifier(JavaModifier.SYNTHETIC)
                .and().areDeclaredInClassesThat().resideInAPackage(root + "..")
                // Static final fields can still share mutable state across runs.
                .should().beFinal()
                .as("no static mutable state under " + root + " (design principle 6)");
    }

    static ArchRule noRandomGeneratorAskedForByName(String root) {
        return noClasses()
                .that().resideInAPackage(root + "..")
                .should(ASK_FOR_A_RANDOM_GENERATOR_BY_NAME)
                .as("no class in " + root + " asks for a random generator by name, because the "
                        + "named ones are absent from runtimes carrying only java.base (ADR-0013)");
    }

    private static final ArchCondition<JavaClass> ASK_FOR_A_RANDOM_GENERATOR_BY_NAME =
            new ArchCondition<>("ask for a random generator by name") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    Stream.<JavaAccess<?>>concat(
                                    item.getMethodCallsFromSelf().stream(),
                                    item.getMethodReferencesFromSelf().stream())
                            .filter(ArchitectureRules::asksForAGeneratorByName)
                            .forEach(access -> events.add(SimpleConditionEvent.satisfied(
                                    access, access.getDescription())));
                }
            };

    private static boolean asksForAGeneratorByName(JavaAccess<?> access) {
        // By package rather than by class, because the two naming methods are repeated on the
        // factory, on RandomGenerator and on each of its five nested kinds, and a list of classes
        // would have to be revisited every time the platform adds another one.
        return access.getTargetOwner().getName().startsWith(RANDOM_PACKAGE)
                && ("of".equals(access.getName()) || "getDefault".equals(access.getName()));
    }

    private static final String RANDOM_PACKAGE = RandomGenerator.class.getPackageName() + ".";

    static ArchRule onlyOneModuleReadsTheEnvironment(String root, String module) {
        return noClasses()
                .that().resideOutsideOfPackage(root + "." + module + "..")
                .and().resideInAPackage(root + "..")
                .should(READ_THE_ENVIRONMENT)
                .as("only " + root + "." + module + " reads the environment or the system "
                        + "properties (ADR-0025)");
    }

    private static final ArchCondition<JavaClass> READ_THE_ENVIRONMENT =
            new ArchCondition<>("read the environment or the system properties") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    Stream.<JavaAccess<?>>concat(
                                    item.getMethodCallsFromSelf().stream(),
                                    item.getMethodReferencesFromSelf().stream())
                            .filter(ArchitectureRules::readsTheEnvironment)
                            .forEach(access -> events.add(SimpleConditionEvent.satisfied(
                                    access, access.getDescription())));
                }
            };

    private static boolean readsTheEnvironment(JavaAccess<?> access) {
        return System.class.getName().equals(access.getTargetOwner().getName())
                && ("getenv".equals(access.getName())
                        || "getProperty".equals(access.getName())
                        || "getProperties".equals(access.getName()));
    }

    static ArchRule moduleHoldsNoDependencyOn(String root, String module, String... forbidden) {
        DescribedPredicate<JavaClass> forbiddenPackages = resideInAnyPackage(forbidden);
        return noClasses()
                .that().resideInAPackage(root + "." + module + "..")
                .should().dependOnClassesThat(forbiddenPackages)
                .as(root + "." + module + " holds no dependency on " + String.join(", ", forbidden)
                        + " (ADR-0004)");
    }
}
