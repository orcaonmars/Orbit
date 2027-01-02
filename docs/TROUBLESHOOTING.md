# Troubleshooting

| Symptom | Try this |
| --- | --- |
| Key rejected | Choose the provider that issued it; check project/model access and credit balance. A chat subscription is not an API key. |
| Local server unavailable | Load the model, start the server and confirm the address in [local setup](OLLAMA.md). Keep network exposure limited to your trusted devices. |
| Reply stops | Check the connection and provider limit. Retry deliberately; do not assume incomplete work ran. |
| Not sure whether a failed message was sent | Open the details under the error. When Pagoda recorded it, "Last step" says whether the request was sent and whether the provider had started to answer. |
| Photo batch unavailable | Use an image-capable model and check the batch requirements. Reduce the batch before retrying. |
| Paired PC unavailable | Keep the PC reachable, confirm both apps support the same pairing protocol, and review a fresh pairing rather than reusing an expired code. |
| Update cannot install | Check the source and signing certificate. Preserve a backup; never bypass a malware or tampering warning. |

If it persists, use the bug-report template with version, expected behavior and a small fictional example. Remove keys, pairing codes, local paths and personal content. [FAQ](FAQ.md) · [Provider setup](PROVIDERS.md)
