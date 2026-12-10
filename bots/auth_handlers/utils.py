import config
from telegram import Update
from telegram.ext import ContextTypes
import logging
log = logging.getLogger(__name__)


async def safe_edit(msg, text, **kwargs):
    try:
        await msg.edit_text(text, **kwargs)
    except Exception as e:
        err = str(e)
        if "Message is not modified" not in err and "message can't be edited" not in err:
            log.warning("[safe_edit] %s", err)

async def safe_edit_by_id(bot, chat_id, message_id, text, **kwargs):
    try:
        await bot.edit_message_text(text, chat_id=chat_id, message_id=message_id, **kwargs)
    except Exception as e:
        err = str(e)
        if "Message is not modified" not in err and "message can't be edited" not in err:
            log.warning("[safe_edit_by_id] %s", err)

async def typing(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    try:
        await ctx.bot.send_chat_action(update.effective_chat.id, "typing")
    except Exception:
        pass

async def api_call(endpoint, data=None, method="POST", extra_headers=None):
    import httpx
    url = f"{config.CORE_API_URL}{endpoint}"
    headers = {"Authorization": f"Bearer {config.CORE_API_KEY}", "Content-Type": "application/json"}
    if extra_headers:
        headers.update(extra_headers)
    async with httpx.AsyncClient(timeout=10) as client:
        try:
            if method == "GET":
                r = await client.get(url, headers=headers, params=data)
            else:
                r = await client.post(url, headers=headers, json=data)
            try:
                body = r.json()
            except ValueError:
                body = None
            if not isinstance(body, dict) or "success" not in body:
                # ответ Javalin об ошибке (429, 401…) — без success/error
                title = body.get("title") if isinstance(body, dict) else None
                return {"success": False, "error": title or f"http {r.status_code}"}
            return body
        except Exception as e:
            return {"success": False, "error": f"unavailable: {e}"}

async def api_get(endpoint, params=None, extra_headers=None):
    return await api_call(endpoint, params, "GET", extra_headers)

def admin_headers(session):
    return {"X-Admin-UUID": session.uuid} if session.uuid else {}
