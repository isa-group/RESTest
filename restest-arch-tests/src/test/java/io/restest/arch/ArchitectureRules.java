/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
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

/**
 * The rules that keep this project's own code organised the way it is meant to be: which parts of
 * the tool are allowed to depend on which others, and which parts may end the program.
 *
 * <p>This class holds the rules themselves; {@link ProductionArchitectureTest} applies them to the
 * real code and {@link ArchitectureRulesSelfTest} applies them to small examples that deliberately
 * break each rule, proving that the rule actually reports what it claims to.
 *
 * <p>Every rule is a factory taking the root package it should reason about. Rules such as "only
 * {@code restest-spec} may see the parser" name module packages in their own text, so they can only
 * be exercised against fixtures if the fixtures live under a parallel package tree. The root
 * parameter is what makes that possible: production passes {@code io.restest}, the self-test passes
 * the mirror package under {@code io.restest.arch.fixtures}.
 */
final class ArchitectureRules {

    private ArchitectureRules() {
    }

    /**
     * "Dependencies point inwards, towards restest-core" - one of this project's own module rules,
     * expressed here as the exact graph the module build files declare, so a change that adds a
     * dependency in the wrong direction fails here rather than being noticed years later.
     *
     * <p>{@code withOptionalLayers} is required because some of these module packages start out with
     * no classes in them and fill in over time. It permits a layer to have no classes; it does not
     * permit a layer to be accessed by someone who may not access it.
     *
     * <p>{@code ensureAllClassesAreContainedInArchitecture} closes a gap that would otherwise exist.
     * {@code consideringOnlyDependenciesInLayers} ignores dependencies of any class that matches no
     * layer, so a package outside the nine module packages this project uses - {@code io.restest.model}
     * or {@code io.restest.oracle}, written in the singular by mistake, for example - would have
     * every one of its dependencies unchecked while the build stayed green. Requiring every class to
     * belong to a layer turns that silent gap into a failure that names the package.
     *
     * <p>A consequence worth knowing before meeting it: this also rejects a class placed directly
     * outside all nine module packages, a root package-level file included. That is the intended
     * reading of the rule - every class belongs to a module - and not an oversight. If a genuine
     * root-level class is ever wanted, it should be added by deliberately exempting it (ArchUnit's
     * {@code ensureAllClassesAreContainedInArchitectureIgnoring}), not by widening one of the layers
     * below to make room for it.
     */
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

    /** A package and one inside it count as two, so a cycle between them is reported. */
    static ArchRule noCyclesBetweenPackages(String root) {
        return slices()
                .matching(root + ".(**)")
                .should().beFreeOfCycles()
                .as("no package under " + root + " depends on itself through others (ADR-0004)");
    }

    /**
     * A third-party library is confined to one module, so replacing it later is a change limited to
     * that one module. Five are, so far: the library that reads OpenAPI documents, the one that sends
     * HTTP requests, the database that stores a run, the one that turns JSON into text, and the one
     * that decides whether a reply matched its declared shape. The forbidden package is a parameter
     * so the self-test can point the same rule at something it can actually depend on, without
     * needing any of those real libraries itself.
     */
    static ArchRule onlyOneModuleDependsOn(String root, String module, String forbiddenPackage) {
        return noClasses()
                .that().resideOutsideOfPackage(root + "." + module + "..")
                .and().resideInAPackage(root + "..")
                .should().dependOnClassesThat().resideInAPackage(forbiddenPackage)
                .as("only " + root + "." + module + " depends on " + forbiddenPackage
                        + " (ADR-0004)");
    }

    /**
     * The same rule for a library two modules are allowed to hold.
     *
     * <p>One library, one module is the usual shape and the one to prefer. A second module is
     * allowed only where the library arrives on its own account rather than being reached for: the
     * reader of a document format is the case, since the specifications a run is pointed at and the
     * lists of values it is given are both written in it.
     */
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

    /**
     * RESTest is usable as a library, embedded inside someone else's program, so nothing but its own
     * command-line module may end the whole process. A library that ends the process takes its host
     * program down with it.
     */
    static ArchRule onlyOneModuleMayTerminateTheProcess(String root, String module) {
        return noClasses()
                .that().resideOutsideOfPackage(root + "." + module + "..")
                .and().resideInAPackage(root + "..")
                .should(TERMINATE_THE_PROCESS)
                .as("only " + root + "." + module + " terminates the process (ADR-0004)");
    }

    /**
     * Reaching a process-terminating method, whether by calling it or by referencing it.
     *
     * <p>Written as a condition rather than with {@code should().callMethod(...)} because ArchUnit
     * models a call and a method reference as different things, and {@code callMethod} sees only the
     * first. {@code System::exit} passed as an {@code IntConsumer} - a fatal-error handler, a
     * shutdown hook - ends the JVM exactly as thoroughly as {@code System.exit(1)} does, so both
     * shapes have to be covered or the rule guards only the obvious half. Each is exercised by its
     * own fixture in {@code ArchitectureRulesSelfTest}.
     *
     * <p>Not exhaustive, and knowingly so. {@code System.exit}, {@code Runtime.exit},
     * {@code Runtime.halt} and {@code ProcessHandle.destroy[Forcibly]} are covered - the last
     * because it is the modern way to reach for the same effect. Reaching any of them through
     * reflection or a {@code MethodHandle} is beyond what any bytecode rule can see, and is left to
     * code review rather than pretended away here.
     *
     * <p>The {@code ProcessHandle} clause is narrowed, for a reason that would otherwise surface as
     * a false positive in someone else's pull request. {@code processHandle.destroy()} reads
     * identically in bytecode whether the handle is this JVM's or a child process's: both are an
     * {@code invokeinterface} on {@code java.lang.ProcessHandle}. Killing a child process is
     * legitimate and sometimes necessary, and does not end our own process, so flagging every
     * {@code destroy} would fail correct code, and a rule that fails correct code gets switched off.
     * The clause therefore fires only where the same class also calls {@code ProcessHandle.current()},
     * which is the only way to obtain a handle on this JVM. Both shapes have fixtures: one that
     * takes its own handle and destroys it, one that reaps a child.
     */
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

    /** {@code ProcessHandle.current()}: the only way to get a handle on the running JVM. */
    private static boolean takesThisProcessHandle(JavaAccess<?> access) {
        return ProcessHandle.class.getName().equals(access.getTargetOwner().getName())
                && "current".equals(access.getName());
    }

    /**
     * "No global mutable state. Two runs must coexist in one JVM." A static field that one run can
     * write to is a channel through which it can corrupt another run happening at the same time.
     *
     * <p>Synthetic fields are excluded, which narrows the rule to what a person can actually write.
     * The exclusion is not theoretical tidiness: it was added after the first production enum switch
     * arrived. A switch over an enum makes the compiler generate a lookup table, and the two
     * compilers this repository meets disagree about it. {@code javac} puts a
     * {@code static final int[] $SwitchMap$...} on a synthetic nested class - final, no violation.
     * The Eclipse compiler, which is what an IDE writes into {@code target/classes} when it builds
     * alongside Maven, puts a {@code private static volatile int[] $SWITCH_TABLE$...} on the enum
     * itself - not final, and reported.
     *
     * <p>The rule would therefore have failed for any contributor whose IDE compiled last, naming
     * their enum switch as global mutable state. Nothing about that report would have been
     * actionable: the field is not in the source, and no run can reach it. A rule that fails correct
     * code gets switched off, and then it guards nothing.
     *
     * <p>Nothing is lost by the exclusion. {@code synthetic} is a modifier only a compiler can set;
     * every static field written in Java source is still subject to the rule, which
     * {@code GenWithStaticMutableState} proves and {@code GenSwitchingOverAnEnum} keeps honest.
     */
    static ArchRule noStaticMutableState(String root) {
        return fields()
                .that().areStatic()
                .and().doNotHaveModifier(JavaModifier.SYNTHETIC)
                .and().areDeclaredInClassesThat().resideInAPackage(root + "..")
                .should().beFinal()
                .as("no static mutable state under " + root + " (design principle 6)");
    }

    /*
     * TODO: extend the rule above to static *final* fields of a mutable type, which it cannot
     * currently see. `static final List<String> SEEN = new ArrayList<>()` has a final reference and
     * writable contents, so it passes the rule while remaining exactly the cross-run channel
     * design principle 6 forbids.
     *
     * It is not a one-line addition, which is why the rule does not attempt it yet. The declared
     * type cannot decide it: `new ArrayList<>()` and `List.of(...)` are both declared `List`, so a
     * rule reading only `field.getRawType()` either misses the first or falsely reports the
     * second - and a rule with false positives gets switched off, at which point it guards nothing.
     * Doing it properly means inspecting each class's static initializer for the constructor it
     * calls.
     *
     * The first record holding a mutable component, `io.restest.core.execution.Payload`'s
     * `byte[]`, was expected to be the occasion for this TODO. It was not: the array is an
     * *instance* component, so it was never within this rule's reach in the first place -
     * `noStaticMutableState` only ever looked at static fields. `Payload` defends itself by
     * convention instead (clone on the way in, clone on the way out, `equals`/`hashCode` written by
     * hand), checked by `PayloadTest`, not by ArchUnit; ADR-0005 records why no static-analysis
     * rule can tell "copies the array" from "keeps the reference" by reading a compact
     * constructor. This TODO remains open, waiting for the first `static final` field of a mutable
     * type to actually appear.
     */

    /**
     * Nothing asks for its source of randomness by name.
     *
     * <p>Java's better-sounding random number generators - {@code L64X128MixRandom} and the rest of
     * that family - are only compulsory from Java 23 on. On 21 and 22 they live in a separate,
     * optional module, {@code jdk.random}, which cut-down runtimes leave out: the official
     * {@code eclipse-temurin} JRE container images for those two releases have no such thing, and
     * neither does anything {@code jlink} or a distroless image produces unless asked. Asking such
     * a runtime for a name it does not have throws before a single request has been sent, which is
     * how an ordinary JRE once stopped the whole tool from starting - on 21, the oldest release
     * this project supports. This is not only about containers, and not only about old releases: a
     * standalone binary compiled ahead of time carries a trimmed runtime as well.
     *
     * <p>RESTest therefore builds the generator {@code java.base} is required to carry, directly.
     * What is reported is every {@code of} and {@code getDefault} in {@code java.util.random}: on
     * the factory, on {@code RandomGenerator} itself, and on each of its nested kinds, all of which
     * offer the same two ways of naming a generator. Naming one is the whole problem, so the rule
     * keys on that rather than on a class: the shortest way to write this mistake is
     * {@code RandomGenerator.of(name)}, which an earlier version of this rule did not see.
     *
     * <p>Two things are deliberately left alone. Holding a {@code RandomGenerator} is untouched -
     * that is the interface every source of values is handed. So is asking which generators a
     * runtime actually has, through {@code RandomGeneratorFactory.all()}, and building one of
     * those: that is the careful thing to do, it works everywhere, and a rule that reported it
     * would be reporting the remedy along with the mistake.
     *
     * <p>Calls and method references both, for the reason spelled out on
     * {@link #TERMINATE_THE_PROCESS}: ArchUnit models the two separately, and a rule written with
     * {@code callMethod} alone would guard only the obvious half.
     */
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

    /** Where Java keeps the generators, the factory, and both ways of naming one. */
    private static final String RANDOM_PACKAGE = RandomGenerator.class.getPackageName() + ".";

    /**
     * Only the command line reads the environment the tool was started in.
     *
     * <p>Every number somebody decided about how RESTest behaves is a setting, and settings are
     * gathered once, in one place, and handed to whatever needs them. A class that reached out to
     * {@code System.getenv} or {@code System.getProperty} at the point where it needed a value
     * would be global state with a friendly name: the second run in the same program would read
     * what the first one's environment said, which is exactly what design principle 6 forbids. It
     * would also be invisible - unprintable by {@code --print-settings}, unrecorded in the report -
     * so a run configured that way is one nobody can explain afterwards.
     *
     * <p>Both ways of asking are covered, and so is {@code System.getProperties}, which hands back
     * the whole map and would otherwise be the way round the other two. Calls and method references
     * both, for the reason spelled out on {@link #TERMINATE_THE_PROCESS}.
     *
     * <p>What this does <em>not</em> reach is a library doing it inside itself. The HTTP client
     * reads proxy settings, the database driver reads a temporary directory; neither is ours to
     * forbid, and neither is a decision this project took.
     */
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

    /**
     * The domain-model module holds no network, parser or other heavy dependency. This checks the
     * "no network" half, which is the one a well-meaning change is most likely to breach by accident.
     */
    static ArchRule moduleHoldsNoDependencyOn(String root, String module, String... forbidden) {
        DescribedPredicate<JavaClass> forbiddenPackages = resideInAnyPackage(forbidden);
        return noClasses()
                .that().resideInAPackage(root + "." + module + "..")
                .should().dependOnClassesThat(forbiddenPackages)
                .as(root + "." + module + " holds no dependency on " + String.join(", ", forbidden)
                        + " (ADR-0004)");
    }
}
