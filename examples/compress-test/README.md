# JavaCapsLock Test Project

This is a test project demonstrating the JavaCapsLock Maven plugin capability analysis with Apache Commons Compress.

## Prerequisites

- Java 17 or higher
- Maven 3.6 or higher
- JavaCapsLock plugin installed locally (`mvn install` in parent directory)

## Building and Running

### Install JavaCapsLock Plugin First

From the parent directory:
```bash
cd ..
mvn clean install
```

### Run Capability Analysis

Basic analysis with text output:
```bash
mvn clean compile
```

The JavaCapsLock plugin will automatically run during the compile phase and display capability analysis results.

### Different Output Formats

JSON output to file:
```bash
mvn clean compile -Pjson-report
# Report will be in target/capslock-report.json
```

SARIF output for security tools:
```bash
mvn clean compile -Psarif-report
# Report will be in target/capslock-report.sarif
```

### Command-line Options

Verbose output:
```bash
mvn compile -Dcapslock.verbose=true
```

Analyze specific package only:
```bash
mvn compile -Dcapslock.package=org.apache.commons:commons-compress
```

Skip analysis:
```bash
mvn compile -Dcapslock.skip=true
```

## Expected Capabilities

When analyzing Apache Commons Compress, you should see capabilities like:

- **CAPABILITY_FILES**: File system operations (read/write)
- **CAPABILITY_UNSAFE_POINTER**: Direct memory manipulation (from compression algorithms)
- **CAPABILITY_NETWORK**: Network operations (if applicable)
- **CAPABILITY_REFLECT**: Reflection usage (if detected)

## Sample Application

The `CompressExample.java` demonstrates various compression operations:
- Creating ZIP archives
- Extracting archives
- GZIP compression/decompression
- Creating TAR archives
- Listing archive contents

Run the example:
```bash
mvn compile exec:java -Dexec.mainClass="com.github.serj.jcapslock.examples.compresstest.CompressExample" -Dexec.args="list myarchive.zip"
```

## Understanding the Output

The capability report shows:
1. **Package name and version**
2. **Detected capabilities** grouped by category
3. **Risk assessment** (HIGH/MEDIUM/LOW)
4. **Usage examples** (in verbose mode)

Example output:
```
Package: org.apache.commons:commons-compress:1.24.0
Capabilities:
  File System:
    • CAPABILITY_FILES - File system operations (read/write/delete)
      └─ org.apache.commons.compress.archivers.zip.ZipFile.<init> → java.io.FileInputStream.<init>
  Native/Unsafe:
    • CAPABILITY_UNSAFE_POINTER - Direct memory manipulation
      └─ org.apache.commons.compress.compressors.lz4.BlockLZ4 → sun.misc.Unsafe.getLong
```

## Troubleshooting

If you get "Plugin not found" error:
1. Ensure JavaCapsLock is installed: `cd .. && mvn clean install`
2. Check Maven settings for local repository configuration

For debugging:
```bash
mvn compile -X  # Maven debug output
```