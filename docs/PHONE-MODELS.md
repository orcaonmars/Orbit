# Run a model on your phone

Pagoda can answer without a key, an account or the internet. The model runs on the phone, and your questions stay there.

Open **Settings → Models and providers** and look for **On this phone**:

- **Gemini Nano** comes from Google and works on some phones. Tap **Check this phone** to find out. Google may collect app and device diagnostics for it.
- **Recommended offline model** is a model that suits your phone's memory: about 1.4 GB to download with 6 GB of memory, or 3 GB with 12 GB. Pagoda downloads over Wi-Fi unless you change that, and checks the file when it arrives.
- **Browse Hugging Face** finds other GGUF models. Pagoda checks whether one fits your phone before you download it.
- **Import a GGUF file** uses one you already have.

Downloaded models need a phone with a 64-bit ARM processor, which almost all recent phones have.

## What to expect

- Small models suit short questions, rewriting and translation. They make more mistakes than large online models, so check what matters.
- Long answers take time and use the battery. Pagoda shows an estimated speed for each model.
- The model remembers less of a long chat than an online one.
- Web search and online providers still need the internet.

For a larger model, [use one on your PC](OLLAMA.md).
