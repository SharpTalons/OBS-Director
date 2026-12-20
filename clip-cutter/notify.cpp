/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "notify.hpp"
#include "main-window.hpp"
#include "ui-kit.hpp"

#include <QApplication>
#include <QCloseEvent>
#include <QGuiApplication>
#include <QHBoxLayout>
#include <QLabel>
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
	setFixedWidth(380);
}

Notice *Notice::show(const QString &key, const QString &glyph, const QString &title, const QString &text,
		     const QList<Button> &buttons, int ms)
{
	/* as the mock-up: the app's name and "now ✕" on top, a round picture, the title and one
	 * line, and two equal buttons with the main one first */
	dismiss(key);
	auto *n = new Notice(key);
	auto *v = new QVBoxLayout(n);
	v->setContentsMargins(16, 14, 16, 14);
	v->setSpacing(10);
	auto *head = new QHBoxLayout;
	head->setSpacing(8);
	auto *icon = new QLabel(n);
	icon->setPixmap(MainWindow::appIcon().pixmap(16, 16));
	icon->setFixedSize(16, 16);
	auto *app = Kit::label(QStringLiteral("OBS Director"), "", n);
	auto *now = Kit::label(QObject::tr("now"), "", n);
	auto *x = new QPushButton(n);
	x->setIcon(Kit::icon("close", Kit::text, 16));
	x->setIconSize(QSize(16, 16));
	x->setFixedSize(20, 20);
	x->setFlat(true);
	x->setCursor(Qt::PointingHandCursor);
	x->setToolTip(QObject::tr("Close"));
	x->setStyleSheet(QString("QPushButton{border:none;background:transparent}QPushButton:hover{background:%1;"
				 "border-radius:10px}")
				 .arg(Kit::control.name()));
	connect(x, &QPushButton::clicked, n, &QWidget::close);
	head->addWidget(icon);
	head->addWidget(app, 1);
	head->addWidget(now);
	head->addWidget(x);
	v->addLayout(head);

	auto *mid = new QHBoxLayout;
	mid->setSpacing(12);
	const bool person = glyph == "person";
	mid->addWidget(Kit::avatar(glyph.isEmpty() ? QStringLiteral("bell") : glyph, person ? Kit::personBg : Kit::bt,
				   person ? Kit::text : Kit::onBt, 40, n),
		       0, Qt::AlignTop);
	auto *words = new QVBoxLayout;
	words->setSpacing(0);
	auto *t = new QLabel(title, n);
	t->setTextFormat(Qt::PlainText);
	t->setWordWrap(true);
	t->setStyleSheet(QString("color:%1;font-size:16px;font-weight:700").arg(Kit::text.name()));
	words->addWidget(t);
	if (!text.isEmpty()) {
		auto *b = new QLabel(text, n);
		b->setTextFormat(Qt::PlainText);
		b->setWordWrap(true);
		b->setStyleSheet(QString("color:%1;font-size:13px").arg(Kit::text2.name()));
		words->addWidget(b);
	}
	mid->addLayout(words, 1);
	v->addLayout(mid);

	if (!buttons.isEmpty()) {
		auto *row = new QHBoxLayout;
		row->setContentsMargins(0, 2, 0, 0);
		row->setSpacing(8);
		for (const Button &bt : buttons) {
			auto *b = new QPushButton(bt.text, n);
			b->setCursor(Qt::PointingHandCursor);
			b->setFixedHeight(32);
			b->setStyleSheet(QString("QPushButton{background:%1;color:%2;border:none;border-radius:8px;"
						 "font-size:13px;font-weight:600}QPushButton:hover{background:%3}")
						 .arg((bt.main ? Kit::blue : Kit::sec).name(),
						      (bt.main ? Kit::onBlue : Kit::onSec).name(),
						      (bt.main ? Kit::blueHover : Kit::secHover).name()));
			auto act = bt.act;
			connect(b, &QPushButton::clicked, n, [n, act] {
				if (act)
					act();
				n->close();
			});
			row->addWidget(b, 1);
		}
		v->addLayout(row);
	}
	open().append(n);
	n->adjustSize();
	place();
	n->QWidget::show();
	QApplication::beep();
	if (ms > 0)
		QTimer::singleShot(ms, n, &QWidget::close);
	return n;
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
	int bottom = a.bottom() - 16;
	for (const QPointer<Notice> &n : open()) {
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
	open().removeAll(QPointer<Notice>(this));
	open().removeAll(QPointer<Notice>());
	QWidget::closeEvent(e);
	QTimer::singleShot(0, [] { place(); });
}
