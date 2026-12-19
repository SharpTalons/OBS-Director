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

Notice *Notice::show(const QString &key, const QString &title, const QString &text, const QList<Button> &buttons,
		     int ms)
{
	dismiss(key);
	auto *n = new Notice(key);
	auto *v = new QVBoxLayout(n);
	v->setContentsMargins(18, 16, 18, 14);
	v->setSpacing(6);
	auto *head = new QHBoxLayout;
	auto *icon = new QLabel(n);
	icon->setPixmap(MainWindow::appIcon().pixmap(20, 20));
	auto *app = new QLabel(QStringLiteral("OBS Director"), n);
	app->setStyleSheet("color:#aab3c5;font-size:12px");
	auto *x = new QPushButton(QStringLiteral("✕"), n);
	x->setFlat(true);
	x->setFixedSize(26, 26);
	x->setToolTip(QObject::tr("Close"));
	x->setStyleSheet("QPushButton{color:#aab3c5;border:none;font-size:14px}QPushButton:hover{color:white}");
	connect(x, &QPushButton::clicked, n, &QWidget::close);
	head->addWidget(icon);
	head->addWidget(app, 1);
	head->addWidget(x);
	v->addLayout(head);
	auto *t = new QLabel(title, n);
	t->setTextFormat(Qt::PlainText);
	t->setWordWrap(true);
	t->setStyleSheet("color:white;font-size:15px;font-weight:600");
	v->addWidget(t);
	if (!text.isEmpty()) {
		auto *b = new QLabel(text, n);
		b->setTextFormat(Qt::PlainText);
		b->setWordWrap(true);
		b->setStyleSheet("color:#d6dbe6;font-size:13px");
		v->addWidget(b);
	}
	if (!buttons.isEmpty()) {
		auto *row = new QHBoxLayout;
		row->setContentsMargins(0, 8, 0, 0);
		row->addStretch(1);
		for (const Button &bt : buttons) {
			auto *b = new QPushButton(bt.text, n);
			b->setCursor(Qt::PointingHandCursor);
			b->setMinimumHeight(32);
			b->setStyleSheet(
				bt.main ? "QPushButton{background:#a6c8ff;color:#0f1a2e;border:none;border-radius:16px;"
					  "padding:0 18px;font-weight:600}QPushButton:hover{background:#c2d8ff}"
					: "QPushButton{background:transparent;color:#a6c8ff;border:1px solid #4a5468;"
					  "border-radius:16px;padding:0 16px}QPushButton:hover{background:#252d3c}");
			auto act = bt.act;
			connect(b, &QPushButton::clicked, n, [n, act] {
				if (act)
					act();
				n->close();
			});
			row->addWidget(b);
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
	r.addRoundedRect(QRectF(rect()).adjusted(0.5, 0.5, -0.5, -0.5), 14, 14);
	p.fillPath(r, QColor(0x1b, 0x21, 0x2c));
	p.setPen(QColor(0x3a, 0x43, 0x55));
	p.drawPath(r);
}

void Notice::closeEvent(QCloseEvent *e)
{
	open().removeAll(QPointer<Notice>(this));
	open().removeAll(QPointer<Notice>());
	QWidget::closeEvent(e);
	QTimer::singleShot(0, [] { place(); });
}
