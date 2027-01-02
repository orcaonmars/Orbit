# Photo benchmark

This checks what Pagoda does with 10, 50, 100 and 200 screenshots, and lets you score a real model on the same questions. Every picture is synthetic and made by the test. No real photo, name or receipt is used.

## Check Pagoda's handling, offline

```
python scripts/photo_benchmark.py check
```

You need Python 3.9 or newer and the [Android build setup](BUILDING.md). No key, account, phone or internet service is used. The same check runs in CI.

The pictures go through the app's own import, batching, sending and saving code. A stand-in service on this computer answers. It knows a picture only if that picture's pixels arrived under the right number, so a mixed-up photo fails the check.

**A full score here says nothing about how accurately any model reads photos.** It shows that every photo was counted and arrived under its own number.

For each set, the check records how many photos were:

- picked, repeated, refused, too large, not possible to open, and copied;
- sent at a readable size, or reported as missing by number;
- answered from, saved, and reopened from disk, where each number must still open the exact original file.

It also records planned and actual requests, the most images in one request, the most requests at once, temporary grid files, and the largest request.

## The sets and the key

The questions, accepted answers and needed photo numbers were fixed before any run. They are in [`key.json`](../app/src/testDebug/resources/photo-benchmark/key.json), and a test fails if the pictures stop matching it. There are two sets of each size, "a" and "b". Any other letter, such as `50-k`, makes a new set that isn't in the key file, for a held-back check.

Each set has:

- two receipts from the same shop on different days, and shops with similar names;
- one order screenshot saved twice, where either copy is a correct source;
- two gate notices that disagree, where the later one is right;
- two pictures without text that differ only in color and in the number of dots;
- one long screenshot with the answer at the bottom;
- a damaged file and, from 50 photos up, a photo deleted before sending;
- questions with no answer, including questions about those two photos;
- from 50 photos up, a question that needs every receipt from one shop.

## Four separate scores

| Score | Meaning |
| --- | --- |
| Right answer | The answer matches the key. |
| Exact photos | The cited photos are exactly an accepted source, with none missing and none extra. |
| Needed photos cited | How many of the needed photos were cited. |
| Correct "not found" | The model said so, cited nothing, and the answer really isn't there. |

"Both" counts right answers that also cite exact photos. A right answer from the wrong photo is not counted there. Invented answers are listed separately.

## Run it with a real model

This sends the synthetic pictures to the service you choose, which may charge you. Nothing is sent without `--send`. Put the key in the `ORBIT_BENCHMARK_KEY` environment variable, never on the command line. For a model on this computer, leave it empty.

```
python scripts/photo_benchmark.py real --route openai --base-url https://api.example.com/v1 --model your-model --sets 10-a --send
```

Use `--route anthropic` or `--route google` without `--base-url` for those services. Start with `10-a`. `--max-requests` limits each set; the default is 20.

The replies and counts are saved in `app/build/photo-benchmark/report-real.json`, without the key. A service doesn't say which photos its model looked at, so "read in detail" stays unknown.

## Check the installed app on a phone

```
python scripts/photo_benchmark.py photos --sets 50-a
```

This writes numbered pictures and `question.txt`. Copy them to the phone, attach them in number order, and paste the question. Check in the draft that photo 1 is `photo-001.png`. Save the reply as text and score it:

```
python scripts/photo_benchmark.py answer --set 50-a reply.txt
```

The damaged and deleted photos aren't written, so a 50-photo set gives 48 pictures. They are last in every set, so the other numbers still match the key.

Note the app version, phone, Android version, model and date with the result.

## Limits

- The offline check runs the app's code on a computer, not the installed APK. It doesn't measure speed, memory, battery or heat on a phone.
- The run uses up to 8 or 20 images per request. A phone with less memory may split a set into more parts.
- The pictures are simple drawings. Real screenshots are harder to read, so a good score here is not a promise about yours.
- One run per set is a sample. Models can answer differently the next time.
- Each picture has a black and white strip at the bottom. It lets the stand-in service tell pictures apart; real models should ignore it.
