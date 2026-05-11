/*
 * NiFiDecrypt.java
 *
 * Decrypts NiFi `flow.xml.gz` sensitive property values (`enc{HEX...}`) by
 * calling into NiFi's own `org.apache.nifi.encrypt.PropertyEncryptorFactory`.
 * Because this is the exact code path NiFi itself uses, it will succeed if
 * and only if NiFi itself can decrypt the value with the given key.
 *
 * Build: see README.md for both `mvn` and plain `javac` instructions.
 */

import org.apache.nifi.encrypt.PropertyEncryptor;
import org.apache.nifi.encrypt.PropertyEncryptorFactory;
import org.apache.nifi.util.NiFiProperties;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public final class NiFiDecrypt {

    private static final Pattern ENC_PATTERN = Pattern.compile("enc\\{([0-9A-Fa-f]+)\\}");

    public static void main(String[] args) throws Exception {
        String keyValue = null;
        String algorithm = "NIFI_PBKDF2_AES_GCM_256";
        String singleValue = null;
        String flowPath = null;
        String nifiPropsPath = null;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--key":              keyValue = args[++i]; break;
                case "--algorithm":        algorithm = args[++i]; break;
                case "--value":            singleValue = args[++i]; break;
                case "--flow":             flowPath = args[++i]; break;
                case "--nifi-properties":  nifiPropsPath = args[++i]; break;
                case "-h":
                case "--help":
                    printUsage(); return;
                default:
                    System.err.println("Unknown argument: " + a);
                    printUsage();
                    System.exit(2);
            }
        }

        // Build `NiFiProperties` either from a `nifi.properties` file or from CLI args
        final NiFiProperties niFiProperties;
        if (nifiPropsPath != null) {
            Properties raw = new Properties();
            try (InputStream in = new FileInputStream(nifiPropsPath)) {
                raw.load(in);
            }
            niFiProperties = NiFiProperties.createBasicNiFiProperties(null, raw);
        } else {
            if (keyValue == null) {
                System.err.println("Either --nifi-properties or --key is required.");
                printUsage();
                System.exit(2);
                return;
            }
            Properties raw = new Properties();
            raw.setProperty(NiFiProperties.SENSITIVE_PROPS_KEY, keyValue);
            raw.setProperty(NiFiProperties.SENSITIVE_PROPS_ALGORITHM, algorithm);
            niFiProperties = NiFiProperties.createBasicNiFiProperties(null, raw);
        }

        // Get the encryptor exactly as NiFi itself does
        PropertyEncryptor encryptor = PropertyEncryptorFactory.getPropertyEncryptor(niFiProperties);

        if (singleValue != null) {
            String hex = stripEncWrapper(singleValue);
            String pt = encryptor.decrypt(hex);
            System.out.println(pt);
            return;
        }

        if (flowPath != null) {
            String content = readFlow(flowPath);
            Matcher m = ENC_PATTERN.matcher(content);
            int count = 0, ok = 0, fail = 0;
            while (m.find()) {
                count++;
                String hex = m.group(1);
                String header = "[" + (hex.length() > 24 ? hex.substring(0, 24) + "..." : hex) + "]";
                try {
                    String pt = encryptor.decrypt(hex);
                    System.out.println(header + "  ->  " + pt);
                    ok++;
                } catch (Exception e) {
                    System.err.println(header + "  ->  FAILED: " + e.getMessage());
                    fail++;
                }
            }
            System.err.println("Summary: " + count + " values found, " + ok + " decrypted, " + fail + " failed.");
            return;
        }

        System.err.println("Nothing to do — pass --value or --flow.");
        printUsage();
        System.exit(2);
    }

    // The `enc{...}` wrapper is removed before calling `PropertyEncryptor.decrypt()`,
    // because the encryptor operates on the inner hex content only.
    private static String stripEncWrapper(String s) {
        s = s.trim();
        Matcher m = ENC_PATTERN.matcher(s);
        if (m.matches()) return m.group(1);
        if (s.matches("[0-9A-Fa-f]+")) return s;     // already raw hex
        throw new IllegalArgumentException("Not a valid enc{...} or hex value: " + s);
    }

    private static String readFlow(String path) throws Exception {
        boolean gz = path.endsWith(".gz");
        try (InputStream in = gz
                ? new GZIPInputStream(new FileInputStream(path))
                : new FileInputStream(path);
             BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
            return sb.toString();
        }
    }

    private static void printUsage() {
        System.err.println("Usage:");
        System.err.println("  java -cp <classpath> NiFiDecrypt [--nifi-properties FILE | --key KEY [--algorithm ALG]]");
        System.err.println("                                   (--value 'enc{...}' | --flow flow.xml.gz)");
        System.err.println();
        System.err.println("  --nifi-properties FILE   Read sensitive props key+algorithm from a nifi.properties file");
        System.err.println("  --key KEY                The value of nifi.sensitive.props.key");
        System.err.println("  --algorithm ALG          The value of nifi.sensitive.props.algorithm");
        System.err.println("                           (default: NIFI_PBKDF2_AES_GCM_256)");
        System.err.println("  --value 'enc{HEX}'       Decrypt a single value");
        System.err.println("  --flow FILE              Scan a flow.xml.gz (or .xml) and decrypt every enc{...} found");
    }
}