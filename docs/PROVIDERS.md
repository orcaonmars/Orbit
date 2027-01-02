# Connect a model on Android

On a new install, tap **Get a free Gemini key** on the first screen. Google’s key page opens; copy the key, come back and
tap **Paste key**. A phone that can run a model itself offers that download instead; the Gemini key is then under **More providers**.

**OpenRouter free models** signs you in through the browser, which brings you back to Pagoda. If it doesn’t, choose **Use a
one-time code instead**. Pagoda only saves the key when its limit is $1 or less.

For any other provider, use the steps below.

1. Open **Settings → Models and providers**. If a connection is open, tap
   **All providers**. Choose the provider that issued your key. Tap **See all
   hosted providers** if it isn’t in the first group.
2. Check the destination shown on the card. Enter the key in its API key field,
   never in a message, address or issue. The built-in online cards set the server
   address for you. The **Get a key** link opens that provider’s website.
3. Choose a chat model from the list or enter its exact **Model ID**. For photos,
   check that this model accepts images. Choose **Save and test**. Pagoda sends the
   model one short message with room for one token of reply. Nothing from your chats goes along. A server without a key is
   only asked for its model list.
4. Return to chat and send a short, non-sensitive question. A successful connection
   check alone doesn’t mean the model can answer. The provider may charge for use.

## Online providers

| Choose | Use | Pick a model |
| --- | --- | --- |
| OpenAI | [A project API key](https://platform.openai.com/api-keys) | Choose **Find models** and pick a chat model your project can use. Leave the default API format unless the model needs Responses. |
| Anthropic | [A workspace key](https://platform.claude.com/settings/keys) | Select a model available to that workspace. The built-in card uses Messages. |
| Google Gemini | [A Gemini key](https://aistudio.google.com/apikey) | Choose **Find models for this key** and select an available Gemini model. |
| OpenRouter | [An OpenRouter key](https://openrouter.ai/settings/keys) | **Find free and available models** shows the public catalog. Keep **Free models only** on for free options; access and limits still apply. Use the full model ID, including the provider prefix. |
| Groq | [A Groq key](https://console.groq.com/keys) | Choose **Find models** and select a chat model available to your organization. |
| Mistral | [A Mistral key](https://console.mistral.ai/api-keys) | Choose a chat model listed for the workspace, not an embedding model. |
| DeepSeek | [A DeepSeek key](https://platform.deepseek.com/api_keys) | Choose **Find models** or use the exact model ID from the provider. |
| xAI | [A console key](https://console.x.ai) | Select a Grok chat model enabled for your team. |

## Your own server

Choose **More: local servers and custom**. Use the server’s base address, not a
web dashboard. Check it before entering a key.

- **Ollama:** [Connect your phone to Ollama](OLLAMA.md) over USB or a trusted local network.
- **LM Studio:** Load a model and start the [local server](https://lmstudio.ai/docs/developer/core/server).
  Follow the [USB steps](OLLAMA.md#connect-over-usb) with port `1234` instead of
  `11434`. Pick **LM Studio** and the loaded model.
- **Self-hosted relay:** Use your relay’s HTTPS address, its relay key and a
  model ID the operator exposes. Don’t paste a different provider’s key.
- **Custom (OpenAI-compatible):** Use the provider’s HTTPS base address, its key
  and a chat model ID. The default is Chat Completions; **Advanced settings →
  API format** also offers Responses when the provider supports it.
- **Custom (Anthropic-compatible):** Choose this card for a Messages endpoint.
  Use its HTTPS API address, key and model ID, not a Chat Completions address.

## Set up from a QR code

In **Models and providers → All providers**, tap **Scan a provider code**. Take a
photo of the code, choose a picture of it or paste it as text. Pagoda shows the
address and the models, then fills in the page. Nothing is saved or sent until
you save there.

To make a code for another phone, open the provider you use and tap **Show as QR
code**. Your API key is never in it. You can also make one with any QR tool:

```
orbit-provider:v1:{"url":"https://llm.example.com","name":"Team server","models":["model-a","model-b"]}
```

| Field | Meaning |
| --- | --- |
| `url` | The base address. `https://`, or `http://` for a server on your own network. |
| `name` | Optional, up to 40 characters. Shown, but never used to recognize a provider. |
| `models` | Optional, up to 40 model IDs. |
| `format` | Optional: `openai` (the default), `openai-responses` or `anthropic`. |

Version 1 cannot verify who made a code. Pagoda refuses codes with a key or
authorization field, even if the code claims you made it. Use a code without
credentials, check the address, then enter your key in the provider settings.
The same rules apply to camera scans, saved images and pasted text.

## Choose which models show

Tap the model name above a chat to open **Models**. A model you have used stays
in that list. To take one out without losing it, open its **⋯** menu and choose
**Hide from this list**. **Show hidden models** at the end of the list brings
them back into view, and search always finds them. The model in use is always
listed. A favorite you hide stops being a favorite.

## What Pagoda tests offline

| Chat format | Connections covered by the tests |
| --- | --- |
| Chat Completions | OpenAI, OpenRouter, Groq, Mistral, DeepSeek, xAI, Ollama, LM Studio, self-hosted relay, and custom OpenAI-compatible |
| Gemini Generate Content | Google Gemini |
| Messages | Anthropic and custom Anthropic-compatible |

The tests feed simulated replies through Pagoda’s three chat readers. They check
streamed text and whether the reply includes token counts. They also check that
canceling a reply closes the stream and that a rate-limit error preserves text already shown.

A separate Responses test reads UTF-8 text and CRLF frames one byte at a time.
It checks that missing token counts stay missing, the stream closes, and text
after completion is ignored. These tests make no live requests and don’t
establish model support, prices, or limits. They don’t test photos, search,
structured output, or tool execution.

**Can’t connect?** Check the selected provider, key permissions and exact model ID.
If the provider has no model list, type the ID yourself. If it reports a limit,
check your balance or wait for the reset. [More questions](FAQ.md)
