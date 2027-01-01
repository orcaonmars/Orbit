// Waits until the pretend provider has the second part of the photos, so the kill lands between two parts.
const until = Date.now() + 60000
let total = 0
while (total < 2 && Date.now() < until) total = json(http.get('http://127.0.0.1:18790/count').body).total
if (total < 2) throw new Error(`Only ${total} requests arrived`)
