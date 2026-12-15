#!/usr/bin/env bash
#
# Fails when a module with production code has no "All coverage checks have been met." in the log
# of a build. It names each such module, with the line JaCoCo wrote instead when it wrote one.
#
#     .github/scripts/check-coverage-checked.sh <log of ./mvnw verify>
#
# JaCoCo lets the build pass without checking a module whose tests left no execution data. They
# leave none after a surefire argLine without @{argLine}, skipTests or -Dmaven.test.skip.exec, and
# jacoco.skip skips the check. So the script trusts the line JaCoCo writes, not a list of settings.
#
# Run it from the root of the checkout. It needs the log of a build on one thread, as CI builds:
# with -T the sections of two modules interleave, and a line is read under the wrong module.

set -euo pipefail

fail() {
  echo "check-coverage-checked: $*" >&2
  exit 1
}

log=${1:?usage: check-coverage-checked.sh <log of ./mvnw verify>}
test -f "$log" || fail "no log at $log"
test -f pom.xml || fail "no pom.xml here: run it from the root of the checkout"

# The modules with production code, read as the mutation job reads them: folders declared in the
# root pom.xml, comments left out, with src/main/java. The log names each by the artifactId of its
# POM, outside <parent>.
artifact_ids=()
while IFS= read -r folder; do
  test -d "$folder/src/main/java" || continue
  artifact_id=$(perl -0777 -ne 's/<!--.*?-->//gs; s{<parent>.*?</parent>}{}s;
    print $1 if m{<artifactId>\s*([^<\s]+)\s*</artifactId>}' "$folder/pom.xml")
  test -n "$artifact_id" || fail "no artifactId in $folder/pom.xml"
  artifact_ids+=("$artifact_id")
done < <(perl -0777 -ne 's/<!--.*?-->//gs; print "$1\n" while m{<module>\s*([^<\s]+)\s*</module>}g' pom.xml)
test "${#artifact_ids[@]}" -gt 0 || fail "found no module with production code: it would check nothing"

# A section starts at "[INFO] --- <plugin>:<version>:<goal> (<id>) @ <artifactId> ---" and ends at
# the next line starting "[INFO] ---". Any execution of the check of JaCoCo counts, whatever its id.
perl -e '
  use strict;
  use warnings;
  $| = 1;
  my ($log, @artifact_ids) = @ARGV;
  my $check = qr/^\[INFO\] --- jacoco(?:-maven-plugin)?:[^:\s]+:check \([^)]*\) @ (\S+) ---$/;
  open(my $in, "<", $log) or die "check-coverage-checked: cannot read $log: $!\n";
  my (%ran, %met, %said);
  my $in_section_of;
  while (my $line = <$in>) {
    # Colour codes, when Maven ran in a terminal, and the \r of a log written on Windows.
    $line =~ s/\e\[[0-9;]*m//g;
    $line =~ s/[\r\n]+\z//;
    if ($line =~ /^\[INFO\] ---/) {
      ($in_section_of) = $line =~ $check;
      $ran{$in_section_of} = 1 if defined $in_section_of;
      next;
    }
    next unless defined $in_section_of;
    $line =~ s/^\[[A-Z]+\] //;
    $met{$in_section_of} = 1 if $line eq "All coverage checks have been met.";
    $said{$in_section_of} //= $line
      if $line =~ /^(?:Skipping JaCoCo|Coverage checks have not been met)/;
  }
  close $in;
  my $unchecked = 0;
  for my $artifact_id (@artifact_ids) {
    if ($met{$artifact_id}) {
      print "checked: $artifact_id\n";
      next;
    }
    $unchecked++;
    my $said = $said{$artifact_id};
    my $why = !$ran{$artifact_id} ? "no check of JaCoCo ran in it"
      : !defined $said ? "its check of JaCoCo did not say: All coverage checks have been met."
      : $said =~ /^Skipping/ ? "JaCoCo did not check its coverage. JaCoCo said: $said"
      : "JaCoCo found its coverage under its thresholds without failing the build."
        . " JaCoCo said: $said";
    print STDERR "$artifact_id: production code, and $why\n";
  }
  exit($unchecked ? 1 : 0);
' "$log" "${artifact_ids[@]}"
