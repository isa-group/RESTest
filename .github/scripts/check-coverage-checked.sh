#!/usr/bin/env bash
#
# Fails when a module with production code has no "All coverage checks have been met." in the log
# of a build, and names each such module with what JaCoCo said instead.
#
#     .github/scripts/check-coverage-checked.sh <log of ./mvnw verify>
#
# JaCoCo lets the build pass without checking a module when its tests left no execution data, as
# after a surefire argLine without @{argLine}, skipTests or -Dmaven.test.skip.exec, and when told to
# skip. So the script trusts the line JaCoCo writes, not a list of the settings that switch it off.
# Run it from the root of the checkout, on the log of a build on one thread, as CI builds.

set -euo pipefail

fail() {
  echo "check-coverage-checked: $*" >&2
  exit 1
}

log=${1:?usage: check-coverage-checked.sh <log of ./mvnw verify>}
test -f "$log" || fail "no log at $log"
test -f pom.xml || fail "no pom.xml here: run it from the root of the checkout"

# The modules with production code, read as the mutation job reads them: declared in the root
# pom.xml, comments left out, with src/main/java. The log names each by the artifactId of its POM,
# outside <parent>.
modules=()
while IFS= read -r module; do
  test -d "$module/src/main/java" || continue
  artifact=$(perl -0777 -ne 's/<!--.*?-->//gs; s{<parent>.*?</parent>}{}s;
    print $1 if m{<artifactId>\s*([^<\s]+)\s*</artifactId>}' "$module/pom.xml")
  test -n "$artifact" || fail "no artifactId in $module/pom.xml"
  modules+=("$artifact")
done < <(perl -0777 -ne 's/<!--.*?-->//gs; print "$1\n" while m{<module>\s*([^<\s]+)\s*</module>}g' pom.xml)
test "${#modules[@]}" -gt 0 || fail "found no module with production code: it would check nothing"

# A section starts at "[INFO] --- <plugin>:<version>:<goal> (<id>) @ <artifactId> ---" and ends at
# the next line starting "[INFO] ---". Any execution of the check of JaCoCo counts, whatever its id.
perl -e '
  use strict;
  use warnings;
  $| = 1;
  my ($log, @modules) = @ARGV;
  my $check = qr/^\[INFO\] --- jacoco(?:-maven-plugin)?:[^:\s]+:check \([^)]*\) @ (\S+) ---$/;
  open(my $in, "<", $log) or die "check-coverage-checked: cannot read $log: $!\n";
  my (%ran, %met, %said);
  my $module;
  while (my $line = <$in>) {
    # Colour codes, when Maven ran in a terminal, and the \r of a log written on Windows.
    $line =~ s/\e\[[0-9;]*m//g;
    $line =~ s/[\r\n]+\z//;
    if ($line =~ /^\[INFO\] ---/) {
      ($module) = $line =~ $check;
      $ran{$module} = 1 if defined $module;
      next;
    }
    next unless defined $module;
    $line =~ s/^\[[A-Z]+\] //;
    $met{$module} = 1 if $line eq "All coverage checks have been met.";
    $said{$module} //= $line if $line =~ /^(?:Skipping JaCoCo|Coverage checks have not been met)/;
  }
  close $in;
  my $unchecked = 0;
  for my $module (@modules) {
    if ($met{$module}) {
      print "checked: $module\n";
      next;
    }
    $unchecked++;
    my $said = $said{$module};
    my $why = !$ran{$module} ? "no check of JaCoCo ran in it"
      : !defined $said ? "its check of JaCoCo did not say: All coverage checks have been met."
      : $said =~ /^Skipping/ ? "JaCoCo did not check its coverage. JaCoCo said: $said"
      : "JaCoCo found its coverage under its thresholds without failing the build."
        . " JaCoCo said: $said";
    print STDERR "$module: production code, and $why\n";
  }
  exit($unchecked ? 1 : 0);
' "$log" "${modules[@]}"
