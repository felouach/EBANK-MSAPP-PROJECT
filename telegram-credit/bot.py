import json
import os
import time
import uuid
from decimal import Decimal, InvalidOperation
from urllib.request import Request, urlopen

TOKEN = os.environ["TELEGRAM_BOT_TOKEN"]
SECRET = os.environ["TELEGRAM_MCP_SECRET"]
MCP = os.getenv("CREDIT_MCP_URL", "http://credit-service:8060/mcp")
STATUS = {"PENDING": "En attente", "ACCEPTED": "Acceptée", "REFUSED": "Refusée"}
drafts = {}


def post(url, data, headers=None):
    request = Request(url, json.dumps(data).encode(), {
        "Content-Type": "application/json", **(headers or {})
    })
    with urlopen(request, timeout=40) as response:
        if response.status == 202:
            return None, response.headers
        if response.headers.get_content_type() == "text/event-stream":
            for line in response:
                if line.startswith(b"data:"):
                    return json.loads(line[5:]), response.headers
        return json.load(response), response.headers


def tool(name, user, **arguments):
    headers = {"Accept": "application/json, text/event-stream"}
    def rpc(method, params, identifier=None):
        body = {"jsonrpc": "2.0", "method": method, "params": params}
        if identifier is not None:
            body["id"] = identifier
        result, response_headers = post(MCP, body, headers)
        if result and "error" in result:
            raise RuntimeError("Erreur du serveur MCP")
        return result, response_headers

    initialized, response_headers = rpc("initialize", {
        "protocolVersion": "2025-06-18", "capabilities": {},
        "clientInfo": {"name": "ebank-telegram-credit", "version": "1.0"}
    }, 1)
    if session := response_headers.get("Mcp-Session-Id"):
        headers["Mcp-Session-Id"] = session
    headers["MCP-Protocol-Version"] = initialized["result"]["protocolVersion"]
    rpc("notifications/initialized", {})
    reply, _ = rpc("tools/call", {"name": name, "arguments": {
        "telegramId": user, "secret": SECRET, **arguments
    }}, 2)
    result = reply["result"]
    if result.get("isError"):
        raise RuntimeError("Outil MCP indisponible ou compte non associé")
    if "structuredContent" in result:
        value = result["structuredContent"]
        return value.get("result", value) if isinstance(value, dict) else value
    def decode(item):
        content = item["text"]
        try:
            return json.loads(content)
        except json.JSONDecodeError:
            return content
    values = [decode(item) for item in result["content"] if item["type"] == "text"]
    return values if len(values) != 1 or (name == "track_credits" and isinstance(values[0], dict)) else values[0]


def telegram(method, **params):
    reply, _ = post(f"https://api.telegram.org/bot{TOKEN}/{method}", params)
    if not reply["ok"]:
        raise RuntimeError("Telegram indisponible")
    return reply["result"]


def handle(message):
    chat = message.get("chat", {})
    sender = message.get("from", {})
    if chat.get("type") != "private" or sender.get("is_bot") or "text" not in message:
        return
    user = sender["id"]
    text = message["text"].strip()
    command, _, argument = text.partition(" ")
    command = command.lower()
    if command == "/lier":
        if not argument or len(argument) != 32:
            reply = "Dans Angular, générez un code puis envoyez /lier suivi du code."
        else:
            reply = "Compte associé." if tool("link_telegram", user, code=argument.strip()) else "Code invalide ou expiré."
    elif command == "/credit":
        drafts[user] = {"stage": "amount", "expires": time.monotonic() + 600}
        reply = "Quel montant souhaitez-vous demander ?"
    elif command == "/annuler":
        drafts.pop(user, None)
        reply = "Brouillon annulé."
    elif command == "/suivi":
        rows = tool("track_credits", user)
        reply = "\n".join(f"{row['reference']} · {STATUS[row['status']]}" for row in rows[:25]) or "Aucune demande."
    elif draft := drafts.get(user):
        if time.monotonic() > draft["expires"]:
            drafts.pop(user)
            reply = "Brouillon expiré. Envoyez /credit pour recommencer."
        elif draft["stage"] == "amount":
            try:
                amount = Decimal(text.replace(",", "."))
                if not amount.is_finite() or not Decimal(1) <= amount <= Decimal(10000000) or amount != amount.quantize(Decimal(".01")):
                    raise ValueError
            except (InvalidOperation, ValueError):
                reply = "Saisissez un montant de 1 à 10 000 000 avec deux décimales au maximum."
            else:
                draft.update(stage="months", amount=format(amount, ".2f"))
                reply = "Quelle durée souhaitez-vous, en mois ?"
        elif draft["stage"] == "months":
            if not text.isascii() or not text.isdecimal() or len(text) > 3 or not 1 <= int(text) <= 360:
                reply = "Saisissez une durée entière de 1 à 360 mois."
            else:
                draft.update(stage="confirm", months=int(text), attempt=str(uuid.uuid4()))
                reply = f"Demande de {draft['amount']} sur {draft['months']} mois. Envoyez /confirmer ou /annuler."
        elif command == "/confirmer" and not argument:
            ref = tool("submit_credit", user, amount=draft["amount"], months=draft["months"], attempt=draft["attempt"])
            drafts.pop(user)
            reply = f"Demande enregistrée. Référence : {ref}. Statut : En attente."
        else:
            reply = "Envoyez /confirmer pour déposer la demande ou /annuler."
    else:
        reply = "Commandes : /lier CODE, /credit, /suivi, /annuler."
    telegram("sendMessage", chat_id=chat["id"], text=reply)


def main():
    if not TOKEN or len(SECRET) < 32:
        print("Renseignez TELEGRAM_BOT_TOKEN et TELEGRAM_MCP_SECRET pour activer Telegram.")
        return
    offset = 0
    while True:
        try:
            for update in telegram("getUpdates", offset=offset, timeout=25, allowed_updates=["message"]):
                offset = update["update_id"] + 1
                if message := update.get("message"):
                    try:
                        handle(message)
                    except Exception:
                        if message.get("chat", {}).get("type") == "private":
                            telegram("sendMessage", chat_id=message["chat"]["id"],
                                     text="Opération indisponible. Vérifiez l’association de votre compte puis réessayez.")
        except Exception as exc:
            print(f"Telegram indisponible : {type(exc).__name__}")
            time.sleep(5)


if __name__ == "__main__":
    main()
