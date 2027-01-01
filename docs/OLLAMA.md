# Use Ollama or LM Studio on your PC from Orbit on Android

**The easiest way is a [paired PC](DESKTOP-PREVIEW.md#chat-with-the-pcs-models).** It is encrypted, works at home and away, and
you don’t open the model server to your network. It carries text only.

Without Orbit Desktop, the phone can also send requests straight to the server, as described below for Ollama. Use this
for chats with photos.

1. [Install Ollama](https://ollama.com/download) and open it on your PC.
2. Download a local chat model that fits the PC. Pick one with image support for
   screenshots. Use [`ollama ls`](https://docs.ollama.com/cli) to check the installed
   name and tag. Avoid cloud models if you want requests to stay on the PC.
3. Choose one connection below. USB keeps Ollama on its default local address.

## Connect over USB

On a computer you control, install [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools).
Enable [USB debugging](https://developer.android.com/studio/debug/dev-options) on
the phone. Connect a data cable and authorize only your own computer. With one
phone connected, run this on the PC:

```sh
adb reverse tcp:11434 tcp:11434
```

This [forwards the phone’s local port](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server)
to Ollama. Open **Settings → Models and providers → More: local servers and
custom → Ollama**. Use `http://127.0.0.1:11434` in **Server URL**. Keep the
cable connected and [test the model](#test-the-model).

After disconnecting you may need to run the command again. To close the tunnel,
run `adb reverse --remove tcp:11434` while connected. Turn off USB debugging
when you’re done.

## Connect over home Wi-Fi

**Plain HTTP chats aren’t encrypted. Orbit sends no key on this route.** Use USB
on shared networks or for sensitive conversations. Never forward this port on
your router.

Use a trusted private network. Ollama normally listens only on the PC. Follow
[Ollama’s instructions](https://docs.ollama.com/faq)
to set `OLLAMA_HOST` to the PC’s private IPv4 address and port, then restart
Ollama. Restrict the PC firewall to the phone. If you can’t restrict access,
use USB instead.

In **Models and providers**, choose **More: local servers and custom → Ollama**.
Enter the PC address in **Server URL**, for example `http://192.168.1.20:11434`.
Replace the example with your PC’s actual address. On a [paired phone](DESKTOP-PREVIEW.md#pair-a-pc)
you can also choose **Orbit Desktop → Local model server → Set up Ollama**.
That fills in a suggested address. Verify it on the PC. A request to such an address
doesn’t use the encrypted pairing connection.

## Test the model

A standard Ollama server doesn’t need a key. Over USB, a blank field keeps any
saved key. If Orbit shows one, make sure it belongs to this server before you
look up models. The Wi-Fi route doesn’t show a key field.

Tap **Find models**, choose the installed model and tap **Save and test**.
Send a short text question before attaching photos.

If the list is empty, check `ollama ls`. If the PC can answer but the phone can’t,
check the cable and port forwarding or the PC’s current private address. Orbit
uses Ollama’s [compatible chat API](https://docs.ollama.com/api/openai-compatibility);
don’t add a chat path to the server address.
