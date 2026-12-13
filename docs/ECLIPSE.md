# Find totality in 200 frames

One image shows the entire Sun covered by the Moon, with a bright corona around it. The other 199 show partial phases. Can your chosen model find the right frame?

## Try it without connecting

In builds from this branch, choose **Try a sample** on the welcome screen before connecting a service. Tap **Play sample** or, with animations disabled, **Show sample answer**. You can skip ahead with **Show answer**. The walkthrough uses a scripted answer, reads no personal photos and makes no service requests. The public 1.1.0 APK supports the exercise below without the walkthrough.

## Run it with your own model

1. [Download the demo set](launch/ad/eclipse-200.zip?raw=true) and extract it. These are purpose-made illustrations and one eclipse photograph. You can test a smaller set first with files 141–150.
2. Start a new chat with a model that accepts photos. Attach the numbered files in ascending order. Ask **Which image shows totality? Give the three-digit number printed on it and explain what you see.**
3. Check the planned extra request count in the photo tray before sending. One chat message can make several paid requests. Only send if you are comfortable with the cost and with the chosen service receiving these images.
4. Watch the progress and compare your answer with the example below. Different models can give different answers or miss details. Use the number printed on the frame if the picker changed the order.

<details>
<summary>See the answer</summary>

Frame **147** shows the corona surrounding a completely dark disk. The others still have a visible crescent or a partly covered Sun.

</details>

## Compare titles

For a variation on the title comparison in [Field Notes](launch/ad/TRANSCRIPT.md), start a fresh chat with just the totality image and ask **Give this shot a title.** On the completed reply, choose **Ask another model**, pick another photo-capable model from the same service and tap **Ask**. Repeat to compare up to four answers including the first. Each comparison resends the question and may resend attachments, which can incur charges. Follow-up messages use the first answer. The two titles in the film are scripted examples.

## How it works

The [photo planner](../app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) uses the service's image limit. When a service accepts eight images and supports grids, each reading request can carry up to 32 photos in two-by-two grids. For 200 photos, that makes seven reading requests, then a final answer. Other limits and context budgets can change the plan.

The [batch reader tests](../app/src/test/java/com/hydrogen/ai/network/PhotoBatchReaderTest.kt) cover the request flow. The [comparison tests](../app/src/test/java/com/hydrogen/ai/model/CompareModelsPolicyTest.kt) cover asking another model.

The totality photograph is [Stephen Rahn’s 2017 eclipse](https://commons.wikimedia.org/wiki/File:Total_Solar_Eclipse_-_8-21-17_%2836765846146%29.jpg), released under CC0. The partial phases are simulated for this exercise.
