// Fails unless the pretend provider received TEXT exactly TIMES times since it started.
// An empty TEXT counts every request.
const seen = json(http.get('http://127.0.0.1:18790/count').body)
const got = TEXT ? (seen.messages[TEXT] || 0) : seen.total
if (got !== Number(TIMES)) throw new Error(`"${TEXT}" was sent ${got} times, expected ${TIMES}`)
