package io.restest.arch;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.ConfigurationLoader;
import com.puppycrawl.tools.checkstyle.DefaultConfiguration;
import com.puppycrawl.tools.checkstyle.PropertiesExpander;
import com.puppycrawl.tools.checkstyle.api.AuditEvent;
import com.puppycrawl.tools.checkstyle.api.AuditListener;
import com.puppycrawl.tools.checkstyle.api.CheckstyleException;
import com.puppycrawl.tools.checkstyle.api.Configuration;
import com.puppycrawl.tools.checkstyle.api.SeverityLevel;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.Function;

final class CheckstyleAudit {

    private CheckstyleAudit() {
    }

    record Finding(Path file, int line, String check, String id, SeverityLevel severity, String message,
            String query) {

        String rule() {
            return id == null ? check : id;
        }
    }

    static DefaultConfiguration load(Path configuration, Properties properties) {
        try {
            return (DefaultConfiguration) ConfigurationLoader.loadConfiguration(configuration.toString(),
                    new PropertiesExpander(properties));
        } catch (CheckstyleException e) {
            throw new IllegalStateException("Could not read " + configuration, e);
        }
    }

    static List<Finding> run(Configuration configuration, List<File> files) {
        return run(configuration, files, event -> null);
    }

    // The query is read while Checkstyle reports the finding, since a filter may keep it only until
    // a finding equal on another file replaces it.
    static List<Finding> run(Configuration configuration, List<File> files, Function<AuditEvent, String> query) {
        List<Finding> findings = new ArrayList<>();
        Checker checker = new Checker();
        try {
            checker.setModuleClassLoader(Checker.class.getClassLoader());
            checker.configure(configuration);
            checker.addListener(new FindingCollector(findings, query));
            checker.process(files);
        } catch (CheckstyleException e) {
            throw new IllegalStateException("Checkstyle could not run on " + files, e);
        } finally {
            checker.destroy();
        }
        return findings;
    }

    // The configuration and every module under it, checks and filters alike.
    static List<Configuration> checksOf(Configuration configuration) {
        List<Configuration> checks = new ArrayList<>(List.of(configuration));
        for (Configuration child : configuration.getChildren()) {
            checks.addAll(checksOf(child));
        }
        return checks;
    }

    static String setting(Configuration module, String name) {
        try {
            return List.of(module.getPropertyNames()).contains(name) ? module.getProperty(name) : null;
        } catch (CheckstyleException e) {
            throw new IllegalStateException("Could not read " + name + " of " + module.getName(), e);
        }
    }

    private record FindingCollector(List<Finding> findings, Function<AuditEvent, String> query)
            implements AuditListener {

        @Override
        public void addError(AuditEvent event) {
            String source = event.getSourceName();
            String check = source.substring(source.lastIndexOf('.') + 1).replaceFirst("Check$", "");
            findings.add(new Finding(Path.of(event.getFileName()), event.getLine(), check,
                    event.getModuleId(), event.getSeverityLevel(), event.getMessage(), query.apply(event)));
        }

        @Override
        public void addException(AuditEvent event, Throwable throwable) {
            throw new IllegalStateException("Checkstyle failed on " + event.getFileName(), throwable);
        }

        @Override
        public void auditStarted(AuditEvent event) {
        }

        @Override
        public void auditFinished(AuditEvent event) {
        }

        @Override
        public void fileStarted(AuditEvent event) {
        }

        @Override
        public void fileFinished(AuditEvent event) {
        }
    }
}
