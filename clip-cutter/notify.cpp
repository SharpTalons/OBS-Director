/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "notify.hpp"
#include "ui-kit.hpp"

#include <QApplication>
#include <QCloseEvent>
#include <QGuiApplication>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QPushButton>
#include <QScreen>
#include <QTextLayout>
#include <QTimer>
#include <QVBoxLayout>
#if QT_VERSION >= QT_VERSION_CHECK(6, 8, 0)
#include <QAccessible>
#endif

namespace {
QList<QPointer<Notice>> &open()
{
	static QList<QPointer<Notice>> list;
	return list;
}

/* [text] broken to [width] with at most [most] lines, the last ending "…" when more was to come;
 * a word longer than a line is broken too */
QString clamped(const QString &text, const QFont &font, int width, int most)
{
	QString all = text;
	all.replace('\n', QChar::LineSeparator);
	QTextLayout layout(all, font);
	QTextOption option;
	option.setWrapMode(QTextOption::WrapAtWordBoundaryOrAnywhere);
	layout.setTextOption(option);
	QStringList lines;
	bool cut = false;
	layout.beginLayout();
	for (QTextLine line = layout.createLine(); line.isValid(); line = layout.createLine()) {
		if (lines.size() == most) {
			cut = true;
			break;
		}
		line.setLineWidth(width);
		lines << all.mid(line.textStart(), line.textLength()).remove(QChar::LineSeparator);
		while (lines.last().endsWith(' '))
			lines.last().chop(1);
	}
	layout.endLayout();
	if (cut) {
		const QFontMetrics fm(font);
		QString &last = lines.last();
		while (!last.isEmpty() && fm.horizontalAdvance(last + QChar(0x2026)) > width)
			last.chop(1);
		last += QChar(0x2026);
	}
	return lines.join('\n');
}
} // namespace

Notice::Notice(const QString &k) : QWidget(nullptr), key(k)
{
	setWindowFlags(Qt::Tool | Qt::FramelessWindowHint | Qt::WindowStaysOnTopHint);
	setAttribute(Qt::WA_ShowWithoutActivating);
	setAttribute(Qt::WA_TranslucentBackground);
	setAttribute(Qt::WA_DeleteOnClose);
	Kit::fixedSize(this, 380, 0);
	setCursor(Qt::PointingHandCursor);
	timer = new QTimer(this);
	timer->setSingleShot(true);
	connect(timer, &QTimer::timeout, this, &QWidget::close);
}

QList<Notice *> Notice::all()
{
	QList<Notice *> out;
	for (const QPointer<Notice> &n : open())
		if (n)
			out << n;
	return out;
}

Notice *Notice::show(const QString &key, const QString &glyph, const QString &title, const QString &text,
		     const QList<Button> &buttons, int ms, std::function<void()> openIt)
{
	Notice *n = nullptr;
	for (const QPointer<Notice> &o : open())
		if (o && o->key == key)
			n = o;
	const bool fresh = !n;
	if (fresh) {
		n = new Notice(key);
		open().append(n);
	}
	n->titleText = title;
	n->lineText = text;
	n->onOpen = std::move(openIt);
	n->glyphName = glyph;
	n->keys = buttons;
	n->fill();
	n->sizeToWords();
	if (fresh) {
		n->QWidget::show();
		QApplication::beep();
	}
	if (ms > 0)
		n->timer->start(ms);
	else
		n->timer->stop();
	return n;
}

Notice *Notice::message(const QString &key, const QString &title, const QString &more, const QString &text,
			const QList<Button> &buttons)
{
	Notice *n = nullptr;
	for (const QPointer<Notice> &o : open())
		if (o && o->key == key)
			n = o;
	const bool fresh = !n;
	if (fresh) {
		n = new Notice(key);
		n->isMessage = true;
		n->setCursor(Qt::ArrowCursor);
		open().append(n);
	}
	const bool news = fresh || n->lineText != text || n->titleText != title;
	n->titleText = title;
	n->moreText = more;
	n->lineText = text;
	n->glyphName = QStringLiteral("phone");
	n->keys = buttons;
	n->setAccessibleName(title);
	n->fill();
	n->sizeToWords();
	if (fresh) {
		n->QWidget::show();
		QApplication::beep();
	}
#if QT_VERSION >= QT_VERSION_CHECK(6, 8, 0)
	if (news && QAccessible::isActive()) {
		QAccessibleAnnouncementEvent said(n, title + ". " + text);
		QAccessible::updateAccessibility(&said);
	}
#else
	Q_UNUSED(news);
#endif
	return n;
}

void Notice::sizeToWords()
{
	ensurePolished();
	for (QWidget *c : findChildren<QWidget *>())
		c->ensurePolished();
	/* as tall as its words wrapped at its own width */
	resize(width(), layout()->totalHeightForWidth(width()));
	place();
}

void Notice::askReply(std::function<bool(const QString &, QString *)> send)
{
	reply = std::move(send);
	replyWhy.clear();
	fill();
	sizeToWords();
	/* asked for by a click: now it may take the keyboard */
	activateWindow();
	if (replyLine)
		replyLine->setFocus(Qt::OtherFocusReason);
}

void Notice::sendReply()
{
	const QString words = replyLine ? replyLine->text().trimmed() : QString();
	if (words.isEmpty() || !reply)
		return;
	QString why;
	if (reply(words, &why)) {
		close();
		return;
	}
	replyWhy = why;
	fill();
	sizeToWords();
}

void Notice::keyPressEvent(QKeyEvent *e)
{
	if (e->key() == Qt::Key_Escape && reply) {
		reply = nullptr; /* back to the keys */
		fill();
		sizeToWords();
		return;
	}
	QWidget::keyPressEvent(e);
}

void Notice::fill()
{
	/* as 27-rest-pc-app (30): round icon, title and one line, ✕; two equal keys under them */
	const QString glyph = glyphName;
	/* what was typed stays when the card is filled again (another message came) */
	const QString typed = replyLine ? replyLine->text() : QString();
	const int cursor = replyLine ? replyLine->cursorPosition() : 0;
	const bool hadKeys = replyLine && replyLine->hasFocus();
	replyLine = nullptr;
	/* a message's words get the room between the round icon and ✕ */
	const int size = isMessage ? 48 : 24;
	const int room = width() - (16 + 12) - 40 - size - 2 * 12;
	if (QLayout *old = layout()) {
		Kit::clear(old);
		delete old;
	}
	auto *v = new QVBoxLayout(this);
	v->setContentsMargins(16, 14, 12, 14);
	v->setSpacing(12);
	auto *top = new QHBoxLayout;
	top->setSpacing(12);
	const QColor *bg = &Kit::bt, *fg = &Kit::onBt;
	if (glyph == "list") {
		bg = &Kit::lvClip;
		fg = &Kit::lvClipInk;
	} else if (glyph == "failed") {
		bg = &Kit::redBg;
		fg = &Kit::rec;
	} else if (glyph == "movie") {
		bg = &Kit::okBg;
		fg = &Kit::ok;
	}
	top->addWidget(Kit::avatar(glyph.isEmpty()     ? QStringLiteral("bell")
				   : glyph == "failed" ? QStringLiteral("movie")
						       : glyph,
				   *bg, *fg, 40, this),
		       0, Qt::AlignTop);
	auto *words = new QVBoxLayout;
	words->setSpacing(2);
	auto *t = new QLabel(titleText, this);
	t->setTextFormat(Qt::PlainText);
	t->setWordWrap(true);
	Kit::style(t, QString("color:%1;font-size: 15px;font-weight:700").arg(Kit::text.name()));
	if (isMessage) {
		t->ensurePolished();
		t->setText(clamped(titleText, t->font(), room, 2));
		t->setAccessibleName(titleText);
	}
	words->addWidget(t);
	if (!moreText.isEmpty()) {
		auto *m = new QLabel(moreText, this);
		m->setTextFormat(Qt::PlainText);
		m->setWordWrap(true);
		Kit::style(m, QString("color:%1;font-size: 13px;font-weight:700").arg(Kit::text.name()));
		words->addWidget(m);
	}
	if (!lineText.isEmpty()) {
		auto *b = new QLabel(lineText, this);
		b->setTextFormat(Qt::PlainText);
		b->setWordWrap(true);
		Kit::style(b, QString("color:%1;font-size: 13px").arg(Kit::text2.name()));
		if (isMessage) {
			b->ensurePolished();
			b->setText(clamped(lineText, b->font(), room, 4));
			b->setAccessibleName(lineText);
		}
		words->addWidget(b);
	}
	if (!replyWhy.isEmpty()) {
		auto *w = new QLabel(replyWhy, this);
		w->setTextFormat(Qt::PlainText);
		w->setWordWrap(true);
		Kit::style(w, QString("color:%1;font-size: 13px").arg(Kit::rec.name()));
		words->addWidget(w);
	}
	words->addStretch(1); /* the words stay at the top, beside the round icon */
	top->addLayout(words, 1);
	auto *x = new QPushButton(this);
	x->setIcon(Kit::icon("close", Kit::text2, 16));
	x->setIconSize(QSize(16, 16));
	x->setFixedSize(size, size);
	x->setFlat(true);
	x->setCursor(Qt::PointingHandCursor);
	x->setToolTip(QObject::tr("Close"));
	x->setAccessibleName(QObject::tr("Close"));
	x->setStyleSheet(QString("QPushButton{border:none;background:transparent}QPushButton:hover{background:%1;"
				 "border-radius:%2px}")
				 .arg(Kit::control.name())
				 .arg(size / 2));
	connect(x, &QPushButton::clicked, this, &QWidget::close);
	top->addWidget(x, 0, Qt::AlignTop);
	v->addLayout(top);
	/* a message's keys are 48 high, the others as they were */
	const QString height = isMessage ? QStringLiteral("min-height: 48px; max-height: 48px; border-radius: 24px;")
					 : QStringLiteral("min-height: 34px; max-height: 34px; border-radius: 17px;");
	if (reply) {
		auto *row = new QHBoxLayout;
		row->setContentsMargins(0, 0, 4, 0);
		row->setSpacing(8);
		auto *line = new QLineEdit(typed, this);
		line->setMaxLength(1000);
		line->setPlaceholderText(tr("Reply to the message"));
		line->setAccessibleName(tr("Reply"));
		Kit::style(line, "min-height: 46px; font-size: 14px;");
		line->setCursorPosition(typed.isEmpty() ? 0 : cursor);
		connect(line, &QLineEdit::returnPressed, this, &Notice::sendReply);
		row->addWidget(line, 1);
		auto *send = Kit::button(tr("Send"), "p", this);
		Kit::style(send, height);
		send->setAutoDefault(false);
		connect(send, &QPushButton::clicked, this, &Notice::sendReply);
		row->addWidget(send);
		v->addLayout(row);
		replyLine = line;
		if (hadKeys)
			line->setFocus(Qt::OtherFocusReason);
	} else if (!keys.isEmpty()) {
		auto *row = new QHBoxLayout;
		row->setContentsMargins(0, 0, 4, 0);
		row->setSpacing(8);
		for (const Button &bt : std::as_const(keys)) {
			/* the Kit's keys: the main one blue, the other tonal */
			auto *b = Kit::button(bt.text, bt.main ? "p" : "", this);
			Kit::style(b, height);
			auto act = bt.act;
			const bool keep = bt.keep;
			connect(b, &QPushButton::clicked, this, [this, act, keep] {
				if (act)
					act();
				if (!keep)
					close();
			});
			row->addWidget(b, 1);
		}
		v->addLayout(row);
	}
	/* new children of a card already on screen */
	if (isVisible())
		for (QWidget *c : findChildren<QWidget *>(Qt::FindDirectChildrenOnly))
			if (!c->testAttribute(Qt::WA_WState_ExplicitShowHide)) /* not the old ones, on their way out */
				c->show();
}

bool Notice::event(QEvent *e)
{
	/* open while the text size changes: as tall as its words are now */
	if (e->type() == static_cast<QEvent::Type>(Kit::TextSizeChanged))
		QTimer::singleShot(0, this, [this] {
			if (layout()) {
				if (isMessage)
					fill(); /* the words are broken again */
				sizeToWords();
			}
		});
	return QWidget::event(e);
}

void Notice::mouseReleaseEvent(QMouseEvent *e)
{
	if (!isMessage && e->button() == Qt::LeftButton && rect().contains(e->position().toPoint())) {
		auto fn = onOpen;
		close();
		if (fn)
			fn();
	}
}

void Notice::dismiss(const QString &key)
{
	for (const QPointer<Notice> &n : open())
		if (n && n->key == key)
			n->close();
}

bool Notice::showing(const QString &key)
{
	for (const QPointer<Notice> &n : open())
		if (n && n->key == key)
			return true;
	return false;
}

void Notice::place()
{
	QScreen *s = QGuiApplication::primaryScreen();
	if (!s)
		return;
	const QRect a = s->availableGeometry();
	/* the newest at the bottom, the older ones above it */
	int bottom = a.bottom() - 16;
	const QList<QPointer<Notice>> list = open();
	for (auto it = list.crbegin(); it != list.crend(); ++it) {
		Notice *n = *it;
		if (!n)
			continue;
		n->move(a.right() - n->width() - 16, bottom - n->height());
		bottom -= n->height() + 10;
	}
}

void Notice::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	QPainterPath r;
	r.addRoundedRect(QRectF(rect()).adjusted(0.5, 0.5, -0.5, -0.5), 16, 16);
	p.fillPath(r, Kit::toast);
	p.setPen(Kit::toastEdge);
	p.drawPath(r);
}

void Notice::closeEvent(QCloseEvent *e)
{
	if (gone) {
		auto fn = std::move(gone);
		gone = nullptr;
		fn();
	}
	open().removeAll(QPointer<Notice>(this));
	open().removeAll(QPointer<Notice>());
	QWidget::closeEvent(e);
	QTimer::singleShot(0, [] { place(); });
}
