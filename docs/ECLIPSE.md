# Find totality in 200 frames

One image shows the entire Sun covered by the Moon, with a bright corona around it. The other 199 show partial phases. Can your chosen model find the right frame?

## Try it without connecting

On builds with **Try a sample**, tap it on the welcome screen and choose **Send sample**. This is a scripted walkthrough on your phone. It uses no key, reads no personal photos and makes no service requests. If you are using the 1.1.0 release, use the image set below instead.

## Run it with your own model

1. [Download the demo set](launch/ad/eclipse-200.zip) and extract it. These are purpose-made illustrations and one eclipse photograph. You can test a smaller set first with files 141–150.
2. Start a new chat with a model that accepts photos. Attach the numbered files in ascending order. Ask **Which image shows totality? Give the three-digit number printed on it and explain what you see.**
3. Check the estimate in the photo tray before sending. One chat message can make several paid requests. Only send if you are comfortable with the cost and with the chosen service receiving these images.
4. Watch the progress and compare your answer with the example below. Different models can give different answers or miss details. Use the number printed on the frame if the picker changed the order.

<details>
<summary>See the answer</summary>

Frame **147** shows the corona surrounding a completely dark disk. The others still have a visible crescent or a partly covered Sun.

</details>

## How it works

The [photo planner](../app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) uses the service's image limit. When a service accepts eight images and supports grids, each reading request can carry up to 32 photos in two-by-two grids. For 200 photos, that makes seven reading requests, then a final answer. Other limits and context budgets can change the plan.

The [batch reader tests](../app/src/test/java/com/hydrogen/ai/network/PhotoBatchReaderTest.kt) cover the request flow. The [comparison tests](../app/src/test/java/com/hydrogen/ai/model/CompareModelsPolicyTest.kt) cover asking another model.

The totality photograph is [Stephen Rahn’s 2017 eclipse](https://commons.wikimedia.org/wiki/File:Total_Solar_Eclipse_-_8-21-17_%2836765846146%29.jpg), released under CC0. The partial phases are simulated for this exercise.
