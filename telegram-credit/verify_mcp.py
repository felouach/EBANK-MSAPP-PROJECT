"""Run inside the Compose network against a disposable demonstration database."""
import json
from urllib.request import Request, urlopen

import bot

FAKE_TELEGRAM_ID = 9000000001
BASE = "http://angular-front"


def call(path, data=None, token=None, form=False):
    import urllib.parse
    headers = {"Content-Type": "application/x-www-form-urlencoded" if form else "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    body = None if data is None else (urllib.parse.urlencode(data) if form else json.dumps(data)).encode()
    with urlopen(Request(BASE + path, body, headers), timeout=15) as response:
        return json.load(response)


token = call("/auth/realms/ebank/protocol/openid-connect/token", {
    "client_id": "ebank-demo-tests", "grant_type": "password",
    "username": "client1", "password": "Ebank-demo-2026!"
}, form=True)["access_token"]
code = call("/CREDIT/telegram-link", {}, token)["code"]
assert bot.tool("link_telegram", FAKE_TELEGRAM_ID, code=code) is True
assert bot.tool("link_telegram", FAKE_TELEGRAM_ID, code=code) is False

def inject(text):
    bot.handle({"chat": {"type": "private", "id": FAKE_TELEGRAM_ID},
                "from": {"id": FAKE_TELEGRAM_ID}, "text": text})

replies = []
bot.telegram = lambda method, **params: replies.append(params["text"])
before = call("/CREDIT/credits", token=token)
for text in ["/credit", "8000", "18", "/annuler"]:
    inject(text)
assert len(call("/CREDIT/credits", token=token)) == len(before)

for text in ["/credit", "8000", "18", "/confirmer"]:
    inject(text)
after = call("/CREDIT/credits", token=token)
previous = {row["reference"] for row in before}
assert len(after) == len(before) + 1
credit = next(row for row in after if row["reference"] not in previous)
assert credit["channel"] == "TELEGRAM" and credit["status"] == "PENDING"
assert credit["reference"] in replies[-1]
inject("/suivi")
assert credit["reference"] in replies[-1]
print("Association à usage unique, annulation, confirmation et suivi MCP validés.")
