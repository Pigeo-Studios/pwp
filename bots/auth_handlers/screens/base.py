from telegram import CopyTextButton, InlineKeyboardButton, InlineKeyboardMarkup

COPY = "copy:"  # данные кнопки «copy:<текст>» — кнопка копирования в буфер (Bot API copy_text, до 256 символов)
NAV_BACK = "nav:back"
NAV_HOME = "nav:home"
NAV_CANCEL = "nav:cancel"

def kb(rows):
    return InlineKeyboardMarkup(rows)

def btn(text, cb):
    return InlineKeyboardButton(text, callback_data=cb)

def row(*btns):
    return list(btns)

def back_row():
    return [btn("⬅ Назад", NAV_BACK), btn("🏠 Главная", NAV_HOME)]

def _button(b):
    """Кнопка из кортежа карточки (подпись, данные): http(s):// — ссылка, «copy:» — копирование, иначе callback_data."""
    if isinstance(b, tuple):
        label, data = b
        if str(data).startswith(("http://", "https://")):
            return InlineKeyboardButton(label, url=data)
        if str(data).startswith(COPY):
            return InlineKeyboardButton(label, copy_text=CopyTextButton(str(data)[len(COPY):]))
        return InlineKeyboardButton(label, callback_data=data)
    return b


def as_rows(x):
    """Приводит клавиатуру к виду «список рядов кнопок»: InlineKeyboardMarkup, ряды кнопок или кортежей карточек."""
    if isinstance(x, InlineKeyboardMarkup):
        return list(x.inline_keyboard)
    if not x:
        return x
    if not isinstance(x[0], (list, tuple)) or (isinstance(x[0], tuple) and len(x[0]) == 2 and isinstance(x[0][0], str)):
        x = [x]  # один ряд
    return [[_button(b) for b in r] for r in x]


def markup(rows):
    rows = as_rows(rows)
    return InlineKeyboardMarkup(rows) if rows else None

def back_kb():
    return kb([row(btn("⬅ Назад", NAV_BACK), btn("🏠 Главная", NAV_HOME))])

def back_cancel_kb():
    """«Назад» — в меню категории, «Отмена» — сброс в главное меню."""
    return kb([row(btn("⬅ Назад", NAV_BACK), btn("❌ Отмена", NAV_CANCEL))])

class Screen:
    """Base screen. name, parent, accepts_text are class attrs.
    render(session) -> (html_text, keyboard_rows)
    on_callback(data, session, ctx) -> None | "screen_name" | (html_text, keyboard_rows)
    on_text(text, session, ctx) -> same as on_callback
    """
    name: str = ""
    parent: str = "main"
    accepts_text: bool = False

    def render(self, session):
        raise NotImplementedError

    def on_callback(self, data: str, session, ctx):
        return None

    def on_text(self, text: str, session, ctx):
        return None
