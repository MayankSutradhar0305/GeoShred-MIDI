# Security Policy

## Supported Versions

| Version | Supported |
| :--- | :--- |
| `1.1.x` | Yes |
| `1.0.x` | Security fixes backported where practical |

## Reporting a Vulnerability

GeoShred MIDI processes native C++ touch/JNI arrays, UDP RTP-MIDI network packets, and Bluetooth LE GATT MIDI data.

- **Do not** disclose vulnerabilities publicly in GitHub issues or pull requests.
- Report security issues privately through GitHub's **Security > Advisories > Report a vulnerability** page on this repository, with clear reproduction steps.

### Response Process

Reports are acknowledged as soon as practical, investigated in private, and released with updated binaries and `SHA256SUMS.txt` hashes.
