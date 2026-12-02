#!/bin/sh
# Checks the app's encrypted files against the real `age` tool, both ways (AGENTS.md: keep files openable with age).
# Needs `age` and `script` (util-linux): both are in the dev image; on CI they come from apt. Run with `make age-interop`.
set -eu
d=core/build/age-interop
pw="correct horse" # the password AgeInteropTest uses

# 1. The app writes a file to a fixed key, and a password-locked key file.
./gradlew :core:test --tests '*AgeInteropTest*' --rerun -q
rm -f "$d/from-age.age" "$d/from-age-password.age" "$d/key-from-app.txt"

# 2. age opens what the app wrote. age reads passwords from the terminal only: `script` gives it one.
age -d -i "$d/identity.txt" "$d/to-age.age" | cmp - "$d/plain.bin"
printf '%s\n' "$pw" | script -qec "age -d -o $d/key-from-app.txt $d/key.age" /dev/null >/dev/null
cmp "$d/key-from-app.txt" "$d/identity.txt"

# 3. The app opens what age wrote (AGE_INTEROP=1 makes the test fail if these files are missing).
age -r "$(cat "$d/recipient.txt")" -o "$d/from-age.age" "$d/plain.bin"
printf '%s\n%s\n' "$pw" "$pw" | script -qec "age -p -o $d/from-age-password.age $d/plain.bin" /dev/null >/dev/null
AGE_INTEROP=1 ./gradlew :core:test --tests '*AgeInteropTest*' --rerun -q
echo "age interop: OK"
