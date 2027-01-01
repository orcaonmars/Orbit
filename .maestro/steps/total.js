// Remembers how many requests the pretend provider has had so far.
output.total = json(http.get('http://127.0.0.1:18790/count').body).total
