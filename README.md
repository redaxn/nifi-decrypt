# nifi-decrypt
Using NiFi's own classes to decrypt `enc{...}` values

This calls into `org.apache.nifi.encrypt.PropertyEncryptorFactory`, which is the same
code path NiFi uses internally at startup to read `flow.xml.gz`. If NiFi can decrypt
the value, this tool will. If this tool can't, NiFi can't either.

Two build options below. Pick whichever fits your environment.

---

### Option 1: Maven (recommended)

Requires Maven 3.6+ and JDK 11+ (or 8 for older NiFi versions; see note below).

```bash
# 1. Make sure `pom.xml` says the SAME NiFi version that wrote your `flow.xml.gz`.
#    Edit <nifi.version>1.27.0</nifi.version> if needed.

# 2. Build the fat jar
mvn clean package

# 3. Run it
java -jar target/nifi-decrypt-1.0.jar \
    --nifi-properties /path/to/conf/nifi.properties \
    --flow /path/to/conf/flow.xml.gz

# Or pass the key/algorithm directly
java -jar target/nifi-decrypt-1.0.jar \
    --key 'vFFB8fpZDyo/IMXAeJjP8+FCht2FrCDj' \
    --algorithm NIFI_PBKDF2_AES_GCM_256 \
    --value 'enc{cb762e2bf4a0...}'
```

#### Finding the right NiFi version

Run on the NiFi installation that originally encrypted the flow:
```bash
ls $NIFI_HOME/lib/ | grep -E "^nifi-(runtime|framework)" | head -3
# example output: nifi-runtime-1.27.0.jar
```
Use that version in `pom.xml`.

---

### Option 2: Plain `javac`/`java` using NiFi's bundled jars

If you already have a NiFi install on the same machine, you don't need Maven at
all, just point the classpath at the jars that came with NiFi. They're already
the exact right version for your flow.

```bash
# Assuming NIFI_HOME=/opt/nifi-1.27.0
export NIFI_HOME=/opt/nifi-1.27.0

# Build the classpath (every jar in `lib/` plus the encrypt-config tool jars in `lib/bootstrap/` or `work/`)
CP=$(find "$NIFI_HOME/lib" -name '*.jar' | paste -sd ':')

# Compile
javac -cp "$CP" -d . NiFiDecrypt.java

# Run
java -cp ".:$CP" NiFiDecrypt \
    --nifi-properties "$NIFI_HOME/conf/nifi.properties" \
    --flow "$NIFI_HOME/conf/flow.xml.gz"

# Single value
 java -cp ".:$CP" NiFiDecrypt \
     --key "vFFB8fpZDyo/IMXAeJjP8+FCht2FrCDj" \
     --algorithm NIFI_PBKDF2_AES_GCM_256 \
     --value "enc{cb762e2bf4a0...}"
 
# Scan a `flow.xml.gz` and print every `enc{...}` value decrypted
java -cp ".:$CP" NiFiDecrypt \
    --key "vFFB8fpZDyo/IMXAeJjP8+FCht2FrCDj" \
    --algorithm NIFI_PBKDF2_AES_GCM_256 \
    --flow ./flow.xml.gz
```

#### Stripped-down classpath

If `lib/` doesn't have everything you need (some NiFi distributions split
classes between `lib/` and `lib/bootstrap/` or the NARs), this is the
minimum set:

```bash
CP=$(find "$NIFI_HOME" \
    \( -name 'nifi-property-encryptor-*.jar' \
    -o -name 'nifi-properties-*.jar' \
    -o -name 'nifi-utils-*.jar' \
    -o -name 'nifi-api-*.jar' \
    -o -name 'slf4j-api-*.jar' \
    -o -name 'bcprov-jdk18on-*.jar' -o -name 'bcprov-jdk15on-*.jar' \) \
    | paste -sd ':')
```

---

### Java version notes

| NiFi version | Min JDK |
|---|---|
| 1.13 and earlier | 8 |
| 1.14 – 1.21      | 8 or 11 |
| 1.22 – 1.27      | 11 |
| 2.0+             | 21 |

Match the JDK you compile and run with to the table above. If you see
`UnsupportedClassVersionError`, that's the symptom of a JDK/NiFi mismatch.

---

### What success/failure looks like

**Success:**
```
[a94640a1d0dcf14e783cc8...]  ->  Pa$$wd
Summary: 1 values found, 1 decrypted, 0 failed.
```

**Failure with wrong key, same error NiFi itself would throw:**
```
[a94640a1d0dcf14e783cc8...]  ->  FAILED: Decryption Failed with Algorithm [AES/GCM/NoPadding]
```
That message verifies the key/algorithm pair is wrong, there's nothing further the
tool can do; the encrypted value cannot be recovered without the original key. Look
for the key in `flow.xml.gz.*` backups, `archive/` subdirectory, or whatever
provisioning system set up that NiFi instance.