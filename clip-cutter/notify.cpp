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
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QPushButton>
#include <QScreen>
#include <QTimer>
#include <QVBoxLayout>

namespace {
QList<QPointer<Notice>> &open()
{
	static QList<QPointer<Notice>> list;
	return list;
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
	n->fill(glyph, buttons);
	n->ensurePolished();
	for (QWidget *c : n->findChildren<QWidget *>())
		c->ensurePolished();
	/* as tall as its words wrapped at its own width */
	n->resize(n->width(), n->layout()->totalHeightForWidth(n->width()));
	place();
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

void Notice::fill(const QString &glyph, const QList<Button> &buttons)
{
	/* as 27-rest-pc-app (30): round icon, title and one line, ✕; two equal keys under them */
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
	words->addWidget(t);
	if (!lineText.isEmpty()) {
		auto *b = new QLabel(lineText, this);
		b->setTextFormat(Qt::PlainText);
		b->setWordWrap(true);
		Kit::style(b, QString("color:%1;font-size: 13px").arg(Kit::text2.name()));
		words->addWidget(b);
	}
	words->addStretch(1); /* the words stay at the top, beside the round icon */
	top->addLayout(words, 1);
	auto *x = new QPushButton(this);
	x->setIcon(Kit::icon("close", Kit::text2, 16));
	x->setIconSize(QSize(16, 16));
	x->setFixedSize(24, 24);
	x->setFlat(true);
	x->setCursor(Qt::PointingHandCursor);
	x->setToolTip(QObject::tr("Close"));
	x->setAccessibleName(QObject::tr("Close"));
	x->setStyleSheet(QString("QPushButton{border:none;background:transparent}QPushButton:hover{background:%1;"
				 "border-radius:12px}")
				 .arg(Kit::control.name()));
	connect(x, &QPushButton::clicked, this, &QWidget::close);
	top->addWidget(x, 0, Qt::AlignTop);
	v->addLayout(top);
	if (!buttons.isEmpty()) {
		auto *row = new QHBoxLayout;
		row->setContentsMargins(0, 0, 4, 0);
		row->setSpacing(8);
		for (const Button &bt : buttons) {
			/* the Kit's keys: the main one blue, the other tonal */
			auto *b = Kit::button(bt.text, bt.main ? "p" : "", this);
			Kit::style(b, "min-height: 34px; max-height: 34px; border-radius: 17px;");
			auto act = bt.act;
			connect(b, &QPushButton::clicked, this, [this, act] {
				if (act)
					act();
				close();
			});
			row->addWidget(b, 1);
		}
		v->addLayout(row);
	}
}

bool Notice::event(QEvent *e)
{
	/* open while the text size changes: as tall as its words are now */
	if (e->type() == static_cast<QEvent::Type>(Kit::TextSizeChanged))
		QTimer::singleShot(0, this, [this] {
			if (layout()) {
				resize(width(), layout()->totalHeightForWidth(width()));
				place();
			}
		});
	return QWidget::event(e);
}

void Notice::mouseReleaseEvent(QMouseEvent *e)
{
	if (e->button() == Qt::LeftButton && rect().contains(e->position().toPoint())) {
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
