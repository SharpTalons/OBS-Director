/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "ui-kit.hpp"

#include <QAccessible>
#include <QAccessibleWidget>
#include <QKeyEvent>
#include <QLabel>
#include <QApplication>
#include <QBoxLayout>
#include <QCoreApplication>
#include <QDialog>
#include <QLineEdit>
#include <QRegularExpressionValidator>
#include <QEnterEvent>
#include <QFocusEvent>
#include <QFontDatabase>
#include <QHash>
#include <QLayout>
#include <QMessageBox>
#include <QPushButton>
#include <QPainter>
#include <QPainterPath>
#include <QPalette>
#include <QSettings>
#include <QStyleHints>
#include <QGuiApplication>
#include <QStyleFactory>
#include <QStyle>
#include <QTimer>
#include <QWidget>

#include <algorithm>
#include <cmath>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <dwmapi.h>
#endif

namespace {
/* Material icons, the same paths as the approved mock-ups (24 x 24) */
const QHash<QString, const char *> &glyphPaths()
{
	static const QHash<QString, const char *> paths = {
		{"close",
		 "M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"},
		{"play", "M8 5v14l11-7z"},
		{"more",
		 "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z"},
		{"search",
		 "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z"},
		{"check", "M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"},
		{"star", "M12 17.27 18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z"},
		{"movie",
		 "M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4h-4z"},
		{"photo",
		 "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z"},
		{"music", "M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z"},
		{"text", "M2.5 4v3h5v12h3V7h5V4h-13zm19 5h-9v3h3v7h3v-7h3V9z"},
		{"cut",
		 "M9.64 7.64c.23-.5.36-1.05.36-1.64 0-2.21-1.79-4-4-4S2 3.79 2 6s1.79 4 4 4c.59 0 1.14-.13 1.64-.36L10 12l-2.36 2.36C7.14 14.13 6.59 14 6 14c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4c0-.59-.13-1.14-.36-1.64L12 14l7 7h3v-1L9.64 7.64zM6 8c-1.1 0-2-.89-2-2s.9-2 2-2 2 .89 2 2-.9 2-2 2zm0 12c-1.1 0-2-.89-2-2s.9-2 2-2 2 .89 2 2-.9 2-2 2zM19 3l-6 6 2 2 7-7V3z"},
		{"share",
		 "M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92s2.92-1.31 2.92-2.92-1.31-2.92-2.92-2.92z"},
		{"edit",
		 "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"},
		{"phone",
		 "M17 1.01 7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14z"},
		{"pc",
		 "M20 18c1.1 0 1.99-.9 1.99-2L22 6c0-1.1-.9-2-2-2H4c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2H0v2h24v-2h-4zM4 6h16v10H4V6z"},
		{"clock",
		 "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z"},
		{"chev", "M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z"},
		{"back", "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"},
		{"folder",
		 "M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z"},
		{"tune",
		 "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z"},
		{"list", "M3 13h2v-2H3v2zm0 4h2v-2H3v2zm0-8h2V7H3v2zm4 4h14v-2H7v2zm0 4h14v-2H7v2zM7 7v2h14V7H7z"},
		{"down", "M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z"},
		{"pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z"},
		{"startHere", "M12.41 7.41 8.83 11H23v2H8.83l3.59 3.59L11 18l-6-6 6-6 1.41 1.41zM4 6v12H2V6h2z"},
		{"endHere", "M11.59 7.41 15.17 11H1v2h14.17l-3.59 3.59L13 18l6-6-6-6-1.41 1.41zM20 6v12h2V6h-2z"},
		{"between", "M3 6h7v12H3zM14 6h7v12h-7z"},
		{"add", "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"},
		{"vol", "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02z"},
		{"drag", "M20 9H4v2h16V9zM4 15h16v-2H4v2z"},
		{"expand", "M16.59 8.59 12 13.17 7.41 8.59 6 10l6 6 6-6z"},
		{"mic",
		 "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z"},
		{"head",
		 "M12 1c-4.97 0-9 4.03-9 9v7c0 1.66 1.34 3 3 3h3v-8H5v-2c0-3.87 3.13-7 7-7s7 3.13 7 7v2h-4v8h3c1.66 0 3-1.34 3-3v-7c0-4.97-4.03-9-9-9z"},
		{"lib",
		 "M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z"},
		{"chat",
		 "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z"},
		{"gear",
		 "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.49.49 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.48.48 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96a.48.48 0 0 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z"},
		{"person",
		 "M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z"},
		{"qr",
		 "M3 11h8V3H3v8zm2-6h4v4H5V5zM3 21h8v-8H3v8zm2-6h4v4H5v-4zM13 3v8h8V3h-8zm6 6h-4V5h4v4zM19 19h2v2h-2zM13 13h2v2h-2zM15 15h2v2h-2zM13 17h2v2h-2zM15 19h2v2h-2zM17 17h2v2h-2zM17 13h2v2h-2zM19 15h2v2h-2z"},
		{"backup",
		 "M13 3a9 9 0 0 0-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42A8.95 8.95 0 0 0 13 21a9 9 0 0 0 0-18zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z"},
		{"lock",
		 "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z"},
		{"minus", "M19 13H5v-2h14v2z"},
		{"chevL", "M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12z"},
		{"undo",
		 "M12.5 8c-2.65 0-5.05.99-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5l2.37-.78C21.08 11.03 17.15 8 12.5 8z"},
		{"redo",
		 "M18.4 10.6C16.55 8.99 14.15 8 11.5 8c-4.65 0-8.58 3.03-9.96 7.22L3.9 16c1.05-3.19 4.05-5.5 7.6-5.5 1.95 0 3.73.72 5.12 1.88L13 16h9V7l-3.6 3.6z"},
		{"replay",
		 "M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z"},
		{"onward",
		 "M18 13c0 3.31-2.69 6-6 6s-6-2.69-6-6 2.69-6 6-6v4l5-5-5-5v4c-4.42 0-8 3.58-8 8s3.58 8 8 8 8-3.58 8-8h-2z"},
		{"first", "M18.41 16.59 13.82 12l4.59-4.59L17 6l-6 6 6 6zM6 6h2v12H6z"},
		{"last", "M5.59 7.41 10.18 12l-4.59 4.59L7 18l6-6-6-6zM16 6h2v12h-2z"},
		{"frameBack", "M6 6h2v12H6zm3.5 6 8.5 6V6z"},
		{"frameOn", "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z"},
		{"zoomIn",
		 "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14zm2.5-4h-2v2H9v-2H7V9h2V7h1v2h2v1z"},
		{"zoomOut",
		 "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14zM7 9h5v1H7z"},
		{"fit",
		 "M3 5v4h2V5h4V3H5c-1.1 0-2 .9-2 2zm2 10H3v4c0 1.1.9 2 2 2h4v-2H5v-4zm14 4h-4v2h4c1.1 0 2-.9 2-2v-4h-2v4zm0-16h-4v2h4v4h2V5c0-1.1-.9-2-2-2z"},
		{"bell",
		 "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"},
	};
	return paths;
}

/* SVG path data (M L H V C S Q T A Z, absolute and relative) to a QPainterPath */
class PathReader {
public:
	explicit PathReader(const char *d) : s(d) {}

	QPainterPath read()
	{
		QPainterPath p;
		QPointF cur, start, lastCtl;
		char cmd = 0, prev = 0;
		while (true) {
			skip();
			if (!*s)
				break;
			if (std::isalpha(static_cast<unsigned char>(*s)))
				cmd = *s++;
			else if (!cmd)
				break;
			const bool rel = std::islower(static_cast<unsigned char>(cmd));
			const QPointF o = rel ? cur : QPointF();
			switch (std::toupper(static_cast<unsigned char>(cmd))) {
			case 'M':
				cur = o + pt();
				p.moveTo(cur);
				start = cur;
				cmd = rel ? 'l' : 'L'; /* more pairs are lines */
				break;
			case 'L':
				cur = o + pt();
				p.lineTo(cur);
				break;
			case 'H':
				cur.setX((rel ? cur.x() : 0) + num());
				p.lineTo(cur);
				break;
			case 'V':
				cur.setY((rel ? cur.y() : 0) + num());
				p.lineTo(cur);
				break;
			case 'C': {
				const QPointF a = o + pt(), b = o + pt();
				cur = o + pt();
				p.cubicTo(a, b, cur);
				lastCtl = b;
				break;
			}
			case 'S': {
				const QPointF a = (prev == 'C' || prev == 'S') ? 2 * cur - lastCtl : cur;
				const QPointF b = o + pt();
				cur = o + pt();
				p.cubicTo(a, b, cur);
				lastCtl = b;
				break;
			}
			case 'Q': {
				const QPointF a = o + pt();
				cur = o + pt();
				p.quadTo(a, cur);
				lastCtl = a;
				break;
			}
			case 'T': {
				const QPointF a = (prev == 'Q' || prev == 'T') ? 2 * cur - lastCtl : cur;
				cur = o + pt();
				p.quadTo(a, cur);
				lastCtl = a;
				break;
			}
			case 'A': {
				const double rx = std::abs(num()), ry = std::abs(num());
				num(); /* rotation: the icons used here have none */
				const bool large = flag(), sweep = flag();
				const QPointF to = o + pt();
				arc(p, cur, to, rx, ry, large, sweep);
				cur = to;
				break;
			}
			case 'Z':
				p.closeSubpath();
				cur = start;
				break;
			default:
				return p;
			}
			prev = static_cast<char>(std::toupper(static_cast<unsigned char>(cmd)));
		}
		return p;
	}

private:
	const char *s;

	void skip()
	{
		while (*s == ' ' || *s == ',' || *s == '\n' || *s == '\t')
			s++;
	}
	double num()
	{
		skip();
		const char *b = s;
		if (*s == '-' || *s == '+')
			s++;
		bool dot = false;
		while (std::isdigit(static_cast<unsigned char>(*s)) || (*s == '.' && !dot)) {
			if (*s == '.')
				dot = true;
			s++;
		}
		if (*s == 'e' || *s == 'E') {
			s++;
			if (*s == '-' || *s == '+')
				s++;
			while (std::isdigit(static_cast<unsigned char>(*s)))
				s++;
		}
		return QByteArray(b, int(s - b)).toDouble();
	}
	bool flag()
	{
		skip();
		const bool f = *s == '1';
		if (*s)
			s++;
		return f;
	}
	QPointF pt()
	{
		const double x = num();
		return {x, num()};
	}
	static void arc(QPainterPath &p, QPointF a, QPointF b, double rx, double ry, bool large, bool sweep)
	{
		if (rx == 0 || ry == 0) {
			p.lineTo(b);
			return;
		}
		/* SVG's endpoint form to a centre and two angles (SVG 1.1, F.6.5) */
		const double dx = (a.x() - b.x()) / 2, dy = (a.y() - b.y()) / 2;
		double l = (dx * dx) / (rx * rx) + (dy * dy) / (ry * ry);
		if (l > 1) {
			rx *= std::sqrt(l);
			ry *= std::sqrt(l);
		}
		double num = rx * rx * ry * ry - rx * rx * dy * dy - ry * ry * dx * dx;
		const double den = rx * rx * dy * dy + ry * ry * dx * dx;
		double k = den > 0 ? std::sqrt(std::max(0.0, num / den)) : 0;
		if (large == sweep)
			k = -k;
		const double cx1 = k * rx * dy / ry, cy1 = -k * ry * dx / rx;
		const QPointF c(cx1 + (a.x() + b.x()) / 2, cy1 + (a.y() + b.y()) / 2);
		auto ang = [](double ux, double uy) {
			return std::atan2(uy, ux);
		};
		const double t1 = ang((dx - cx1) / rx, (dy - cy1) / ry);
		double dt = ang((-dx - cx1) / rx, (-dy - cy1) / ry) - t1;
		if (sweep && dt < 0)
			dt += 2 * M_PI;
		else if (!sweep && dt > 0)
			dt -= 2 * M_PI;
		/* Qt counts angles the other way round, with y up */
		p.arcTo(QRectF(c.x() - rx, c.y() - ry, 2 * rx, 2 * ry), -t1 * 180 / M_PI, -dt * 180 / M_PI);
	}
};

const QPainterPath &glyphPath(const QString &name)
{
	static QHash<QString, QPainterPath> cache;
	auto it = cache.find(name);
	if (it == cache.end()) {
		const char *d = glyphPaths().value(name, nullptr);
		QPainterPath p = d ? PathReader(d).read() : QPainterPath();
		p.setFillRule(Qt::WindingFill);
		it = cache.insert(name, p);
	}
	return *it;
}

QString css(const QColor &c)
{
	return c.alpha() == 255
		       ? c.name()
		       : QStringLiteral("rgba(%1,%2,%3,%4)").arg(c.red()).arg(c.green()).arg(c.blue()).arg(c.alpha());
}
struct Swatch {
	const char *name;
	QColor *color;
	QColor dark, light;
};

/* every colour of the app, dark and light; light is Material 3's light scheme from the same blue */
QList<Swatch> &swatches()
{
	using namespace Kit;
	static QList<Swatch> all = {
		{"ground", &ground, {0x1f, 0x21, 0x25}, {0xf3, 0xf3, 0xf3}},
		{"side", &side, {0x19, 0x1b, 0x1e}, {0xeb, 0xeb, 0xeb}},
		{"surface", &surface, {0x2a, 0x2d, 0x32}, {0xfb, 0xfb, 0xfb}},
		{"surface2", &surface2, {0x32, 0x36, 0x3c}, {0xf0, 0xf0, 0xf0}},
		{"control", &control, {0x3e, 0x41, 0x48}, {0xe6, 0xe6, 0xe6}},
		{"line", &line, {0x5c, 0x60, 0x68}, {0xc8, 0xc8, 0xc8}},
		{"divider", &divider, {0x3a, 0x3d, 0x43}, {0xe5, 0xe5, 0xe5}},
		{"text", &text, {0xf3, 0xf3, 0xf6}, {0x1b, 0x1b, 0x1b}},
		{"text2", &text2, {0xd4, 0xd6, 0xde}, {0x44, 0x44, 0x44}},
		{"muted", &muted, {0xb4, 0xb7, 0xc0}, {0x5f, 0x5f, 0x5f}},
		{"blue", &blue, {0xaa, 0xc9, 0xff}, {0x00, 0x5f, 0xb8}},
		{"onBlue", &onBlue, {0x00, 0x30, 0x5f}, {0xff, 0xff, 0xff}},
		{"sec", &sec, {0x3f, 0x4a, 0x5c}, {0xe1, 0xeb, 0xf7}},
		{"onSec", &onSec, {0xe0, 0xe9, 0xfb}, {0x0b, 0x3a, 0x6e}},
		{"bt", &bt, {0x0b, 0x4a, 0x8a}, {0xdb, 0xe9, 0xf9}},
		{"onBt", &onBt, {0xe0, 0xea, 0xff}, {0x00, 0x30, 0x66}},
		{"ok", &ok, {0x95, 0xe8, 0xb9}, {0x0f, 0x7b, 0x0f}},
		{"online", &online, {0x74, 0xdc, 0xa3}, {0x13, 0x8a, 0x38}},
		{"rec", &rec, {0xff, 0xb7, 0xae}, {0xc4, 0x2b, 0x1c}},
		{"amber", &amber, {0xf5, 0xc9, 0x6f}, {0x8a, 0x53, 0x00}},
		{"waitBg", &waitBg, {0x44, 0x38, 0x1c}, {0xff, 0xf4, 0xce}},
		{"okBg", &okBg, {0x1c, 0x3e, 0x2f}, {0xdf, 0xf6, 0xdd}},
		{"redBg", &redBg, {0x55, 0x20, 0x1f}, {0xfd, 0xe7, 0xe9}},
		{"redHover", &redHover, {0x65, 0x28, 0x29}, {0xf9, 0xd5, 0xd9}},
		{"onRedBg", &onRedBg, {0xff, 0xda, 0xd6}, {0x5c, 0x0b, 0x08}},
		{"sysbar", &sysbar, {0x17, 0x18, 0x1b}, {0xeb, 0xeb, 0xeb}},
		{"vsep", &vsep, {0x45, 0x48, 0x4f}, {0xc8, 0xc8, 0xc8}},
		{"secHover", &secHover, {0x4b, 0x58, 0x70}, {0xd1, 0xe0, 0xf2}},
		{"blueHover", &blueHover, {0xc2, 0xd8, 0xff}, {0x19, 0x6e, 0xbf}},
		{"menu", &menu, {0x33, 0x36, 0x3c}, {0xf9, 0xf9, 0xf9}},
		{"field", &field, {0x25, 0x28, 0x2d}, {0xff, 0xff, 0xff}},
		{"outline", &outline, {0x96, 0x9a, 0xa3}, {0x8a, 0x8a, 0x8a}},
		{"selRow", &selRow, {0xaa, 0xc9, 0xff, 22}, {0x00, 0x5f, 0xb8, 20}},
		{"oHover", &oHover, {0xaa, 0xc9, 0xff, 24}, {0x00, 0x5f, 0xb8, 18}},
		{"toast", &toast, {0x2c, 0x2f, 0x35}, {0xf9, 0xf9, 0xf9}},
		{"toastEdge", &toastEdge, {0x43, 0x46, 0x4d}, {0xd6, 0xd6, 0xd6}},
		{"edGround", &edGround, {0x17, 0x19, 0x1d}, {0xec, 0xec, 0xec}},
		{"edDialog", &edDialog, {0x1f, 0x21, 0x25}, {0xf3, 0xf3, 0xf3}},
		{"edPanel", &edPanel, {0x24, 0x27, 0x2b}, {0xf7, 0xf7, 0xf7}},
		{"kept", &kept, {0xd5, 0xe3, 0xff}, {0x00, 0x5f, 0xb8}},
		{"wave", &wave, {0x6a, 0x6e, 0x76}, {0xc4, 0xc4, 0xc4}},
		{"skipBar", &skipBar, {0x8a, 0x5a, 0x5c}, {0xe8, 0xae, 0xa6}},
		{"edBand", &edBand, {0x3f, 0x4a, 0x5c, 140}, {0xdb, 0xe9, 0xf9, 160}},
		{"personBg", &personBg, {0x3d, 0x31, 0x59}, {0xec, 0xe3, 0xfb}},
		{"lvSession", &lvSession, {0x00, 0x31, 0x5f}, {0xdb, 0xe9, 0xf9}},
		{"lvSessionInk", &lvSessionInk, {0xa6, 0xc8, 0xff}, {0x00, 0x3e, 0x7e}},
		{"lvClip", &lvClip, {0x4f, 0x37, 0x8b}, {0xec, 0xe3, 0xfb}},
		{"lvClipInk", &lvClipInk, {0xea, 0xdd, 0xff}, {0x5b, 0x3d, 0x99}},
		{"lvVideoTop", &lvVideoTop, {0x1f, 0x5a, 0x54}, {0xd4, 0xf2, 0xed}},
		{"lvVideoEnd", &lvVideoEnd, {0x0c, 0x1f, 0x1d}, {0xa4, 0xdd, 0xd4}},
		{"cardEdge", &cardEdge, {0x34, 0x37, 0x3c}, {0xe3, 0xe3, 0xe3}},
		/* a service's card: one step from the page, dark enough for the date tiles to stand on it */
		{"serviceCard", &serviceCard, {0x17, 0x19, 0x1d}, {0xff, 0xff, 0xff}},
		{"lvVideoInk", &lvVideoInk, {0x9c, 0xf2, 0xe8}, {0x00, 0x53, 0x4c}},
		{"edClip", &edClip, {0x12, 0x2b, 0x4c}, {0xd6, 0xe6, 0xfa}},
		{"edPicture", &edPicture, {0x00, 0x00, 0x00}, {0x00, 0x00, 0x00}},
		{"onPicture", &onPicture, {0xc4, 0xc6, 0xd0}, {0xc4, 0xc6, 0xd0}},
	};
	return all;
}

bool lightNow = false;
int stepNow = 2;
constexpr double kTextFactors[] = {0.8, 0.9, 1.0, 1.15, 1.3};

int scaled(int n, bool down = false)
{
	if (n <= 0)
		return n;
	const double v = n * kTextFactors[stepNow];
	return std::max(1, int(down ? std::floor(v) : std::lround(v)));
}

/* every size in a style sheet, at the chosen text size */
QString sized(const QString &in)
{
	if (stepNow == 2)
		return in;
	static const QRegularExpression re(
		QStringLiteral("(font-size|min-height|max-height|min-width|max-width|border-radius|"
			       "border-top-left-radius|border-top-right-radius|border-bottom-left-radius|"
			       "border-bottom-right-radius): (\\d+)px"));
	QString out;
	qsizetype from = 0;
	for (auto it = re.globalMatch(in); it.hasNext();) {
		const auto m = it.next();
		const QString what = m.captured(1);
		const int n = m.captured(2).toInt();
		/* a corner rounder than half its box would be drawn square */
		const int to = what == "font-size" ? Kit::px(n) : scaled(n, what.endsWith("radius"));
		out += in.mid(from, m.capturedStart(2) - from) + QString::number(to);
		from = m.capturedEnd(2);
	}
	return out + in.mid(from);
}

const char *kSheet = R"(
QWidget { color: {text}; }
QMainWindow, QDialog, QMessageBox { background: {ground}; }
QWidget#side { background: {side}; }
QWidget#content, QWidget#page, QScrollArea, QScrollArea > QWidget > QWidget#page { background: {ground}; }
QFrame#strip { background: {surface}; border-bottom: 1px solid {divider}; }
QFrame#card { background: {surface}; border: 1px solid {cardEdge}; border-radius: 16px; }
QFrame#cardHead { background: {surface2}; border-top-left-radius: 16px; border-top-right-radius: 16px; }
QFrame#cardHead[alone="true"] { border-radius: 16px; }
QFrame#cardHead[tone="wait"] { background: {waitBg}; }
QFrame#cardRow { background: transparent; border-top: 1px solid {divider}; }
QFrame#cardRow[sel="true"] { background: {selRow}; border-left: 3px solid {blue}; }
QFrame#cardRow[last="true"] { border-bottom-left-radius: 16px; border-bottom-right-radius: 16px; }
QFrame#sysbar { background: {sysbar}; border-top: 1px solid {divider}; }
QFrame#sysbar QLabel { font-size: 12px; color: {text2}; }
QFrame#sysbar QLabel[r="g"] { color: {ok}; font-weight: 600; }
QFrame#sysbar QFrame#vsep { background: {vsep}; }
QLabel#dot { background: {ok}; border-radius: 4px; }
QLabel#dot[off="true"] { background: {outline}; }
QLabel { background: transparent; font-size: 14px; }
QLabel[r="h1"] { font-size: 20px; font-weight: 500; }
QLabel[r="app"] { font-size: 15px; font-weight: 600; }
QLabel[r="b"] { font-weight: 600; }
QLabel[r="b14"] { font-size: 14px; font-weight: 600; }
QLabel[r="b15"] { font-size: 15px; font-weight: 600; }
QLabel[r="b18"] { font-size: 18px; font-weight: 600; }
QLabel[r="sub"] { font-size: 12px; color: {text2}; }
QLabel[r="value"] { font-size: 14px; font-weight: 600; color: {blue}; }
QLabel[r="sub13"] { font-size: 13px; color: {text2}; }
QLabel[r="muted"] { font-size: 12px; color: {muted}; }
QLabel[r="over"] { font-size: 12px; font-weight: 600; color: {blue}; letter-spacing: 1px; }
QLabel[r="wait"] { font-size: 15px; font-weight: 600; color: {amber}; }
QLabel[r="mono"] { font-variant-numeric: tabular-nums; font-weight: 600; }
QLabel[r="cnt"] { font-size: 12px; color: {text2}; }
QLabel[r="link"] { color: {blue}; font-weight: 700; }
QLabel[pill] { border-radius: 13px; padding: 0 10px; font-size: 12px; font-weight: 600; min-height: 26px; max-height: 26px; }
QLabel[pill="ok"] { background: {okBg}; color: {ok}; }
QLabel[pill="wait"] { background: {waitBg}; color: {amber}; }
QLabel[pill="blue"] { background: {bt}; color: {onBt}; }
QLabel[pill="grey"] { background: {control}; color: {text2}; }
QLabel[pill="red"] { background: {redBg}; color: {rec}; }
QPushButton { background: {sec}; color: {onSec}; border: none; border-radius: 16px; min-height: 32px; max-height: 32px;
	padding: 0 12px; font-size: 13px; font-weight: 600; }
QPushButton:hover { background: {secHover}; }
QPushButton:disabled { background: {control}; color: {muted}; }
QPushButton[k="p"] { background: {blue}; color: {onBlue}; }
QPushButton[k="p"]:hover { background: {blueHover}; }
QPushButton[k="p"]:disabled, QPushButton[k="amber"]:disabled { background: {control}; color: {muted}; }
QPushButton[k="o"] { background: transparent; border: 1px solid {line}; color: {blue}; }
QPushButton[k="o"]:hover { background: {oHover}; }
QPushButton[k="danger"] { background: {redBg}; color: {rec}; }
QPushButton[k="danger"]:hover { background: {redHover}; }
QPushButton[k="kb"] { background: transparent; min-width: 32px; max-width: 32px; padding: 0; }
QPushButton[k="kb"]:hover { background: {control}; }
QPushButton[k="big"] { min-height: 44px; max-height: 44px; border-radius: 22px; font-size: 15px; }
QPushButton[k="crumb"] { background: transparent; color: {text2}; padding: 0 4px; font-size: 13px; font-weight: 400; }
QPushButton[k="crumb"]:hover { color: {text}; }
QPushButton:focus { outline: none; }
QLineEdit { background: {field}; color: {text}; border: 1px solid {line}; border-radius: 8px; padding: 5px 8px;
	selection-background-color: {bt}; }
QLineEdit:focus { border-color: {blue}; }
QMenu { background: {menu}; border-radius: 12px; padding: 8px 0; }
QMenu::item { padding: 9px 24px 9px 16px; color: {text}; font-size: 14px; }
QMenu::item:selected { background: {control}; }
QMenu::item:disabled { color: {muted}; }
QMenu::separator { height: 1px; background: {line}; margin: 6px 0; }
QToolTip { background: {control}; color: {text}; border: none; padding: 6px 8px; }
QScrollArea { border: none; }
QScrollBar:vertical { background: transparent; width: 10px; margin: 2px; }
QScrollBar::handle:vertical { background: {line}; border-radius: 3px; min-height: 30px; }
QScrollBar::add-line, QScrollBar::sub-line { height: 0; width: 0; }
QScrollBar::add-page, QScrollBar::sub-page { background: transparent; }
QTableWidget, QTreeWidget { background: {surface}; border: none; border-radius: 12px; gridline-color: {divider}; }
QHeaderView::section { background: {surface2}; color: {text2}; border: none; padding: 6px 8px; }
QCheckBox { spacing: 10px; }
QLineEdit#search { background: {surface2}; border: 1px solid {divider}; border-radius: 18px; padding: 0 10px 0 2px;
	min-height: 34px; max-height: 34px; font-size: 13px; }
QLineEdit#search:focus { border-color: {blue}; }
QPushButton[k="seg"] { background: {control}; color: {text2}; border-radius: 16px; padding: 0 14px; font-weight: 600; }
QPushButton[k="seg"]:hover { background: {secHover}; color: {onSec}; }
QPushButton[k="seg"]:checked { background: {sec}; color: {onSec}; }
QPushButton[k="amber"] { background: {amber}; color: {surface}; }
QPushButton[k="amber"]:hover { background: {amber}; border: 1px solid {text}; }
QPushButton[k="text"] { background: transparent; color: {blue}; padding: 0 8px; }
QPushButton[k="text"]:hover { background: {oHover}; }
QLabel[pill="say"] { background: transparent; color: {text2}; font-weight: 500; padding: 0; }
QLabel[pill="sayOk"] { background: transparent; color: {ok}; font-weight: 500; padding: 0; }
QLabel[pill="sayWait"] { background: transparent; color: {amber}; font-weight: 500; padding: 0; }
QLabel[pill="sayRed"] { background: transparent; color: {rec}; font-weight: 500; padding: 0; }
QLabel[pill="sayBlue"] { background: transparent; color: {blue}; font-weight: 600; padding: 0; }
QWidget#pageHead { background: {ground}; }
QFrame#banner { background: {surface2}; border-radius: 12px; }
QFrame#serviceCard { background: transparent; border: none; }
QFrame#dayHead { background: transparent; border: none; border-radius: 15px; }
QFrame#clipRow { background: transparent; border-bottom: 1px solid {divider}; }
QFrame#clipRow[last="true"] { border-bottom: none; }
QFrame#clipRow:hover, QFrame#personRow:hover, QFrame#dayHead:hover, QFrame#tile:hover { background: {oHover}; }
QFrame#clipRow[sel="true"], QFrame#personRow[sel="true"], QFrame#tile[sel="true"] { background: {selRow}; }
QFrame#making { background: {lvSession}; border-radius: 18px; }
QLabel[r="onMaking"] { color: {lvSessionInk}; font-size: 12px; font-weight: 600; }
QFrame#tile, QFrame#personRow { background: transparent; border-radius: 12px; }
QFrame#personPanel { background: {surface}; border: 1px solid {cardEdge}; border-radius: 18px; }
QFrame#personPanel QScrollArea, QFrame#personPanel QWidget#qt_scrollarea_viewport, QWidget#personPage {
	background: transparent; border: none; }
QFrame#ask { background: {waitBg}; border-radius: 14px; }
QFrame#sentList, QFrame#rightRow { background: transparent; border-top: 1px solid {divider}; }
QFrame#setRow { background: transparent; border-bottom: 1px solid {divider}; }
QPushButton[k="cat"] { background: transparent; color: {text2}; text-align: left; border-radius: 12px; padding: 0 12px;
	min-height: 36px; max-height: 36px; font-size: 13px; font-weight: 500; }
QPushButton[k="cat"]:hover { background: {oHover}; }
QPushButton[k="cat"]:checked { background: {sec}; color: {onSec}; font-weight: 700; }
QLabel[r="section"] { font-size: 13px; font-weight: 600; color: {text2}; }
QLabel[r="h2"] { font-size: 18px; font-weight: 600; }
QLabel[r="warn"] { font-size: 12px; color: {amber}; }
QLabel[r="role"] { font-size: 12px; font-weight: 600; color: {muted}; }
QLabel[r="roleCtl"] { font-size: 12px; font-weight: 700; color: {blue}; }
QFrame[lit="true"], QFrame#clipRow[lit="true"], QFrame#tile[lit="true"], QFrame#personRow[lit="true"],
	QFrame#ask[lit="true"], QFrame#sentList[lit="true"], QFrame#dayHead[lit="true"] { background: {selRow};
	border: 2px solid {blue}; border-radius: 12px; }
QWidget[pcpage="true"] QPushButton:focus { border: 2px solid {text}; padding: 0 10px; }
QWidget[pcpage="true"] QPushButton[k="o"]:focus { padding: 0 11px; }
QWidget[pcpage="true"] QLineEdit:focus { border: 2px solid {blue}; }
)";

bool windowsIsLight()
{
#if QT_VERSION >= QT_VERSION_CHECK(6, 5, 0)
	return QGuiApplication::styleHints()->colorScheme() == Qt::ColorScheme::Light;
#elif defined(Q_OS_WIN)
	return QSettings("HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
			 QSettings::NativeFormat)
		       .value("AppsUseLightTheme", 0)
		       .toInt() != 0;
#else
	return false;
#endif
}
} // namespace

namespace Kit {

Theme savedTheme()
{
	const QString v = QSettings().value("appearance").toString();
	return v == "light" ? Theme::Light : v == "dark" ? Theme::Dark : Theme::System;
}

void saveTheme(Theme t)
{
	QSettings().setValue("appearance", t == Theme::Light ? "light" : t == Theme::Dark ? "dark" : "system");
}

Hue dayHue(const QDate &day)
{
	return day.dayOfWeek() == Qt::Sunday     ? Hue::Sunday
	       : day.dayOfWeek() == Qt::Saturday ? Hue::Saturday
						 : Hue::Weekday;
}

DayTone hueTone(Hue hue)
{
	/* dark: the phone's tones; light: the same hues, its bright one the deeper */
	static const DayTone dark[] = {{{0x3f, 0x75, 0xc0}, Qt::white, {0xa6, 0xc8, 0xff}, {0x00, 0x31, 0x5f}},
				       {{0x32, 0x7e, 0x90}, Qt::white, {0x7f, 0xd6, 0xe8}, {0x00, 0x36, 0x3f}},
				       {{0x7c, 0x66, 0xbf}, Qt::white, {0xcd, 0xb8, 0xff}, {0x2a, 0x18, 0x60}},
				       {{0xad, 0x5a, 0x8a}, Qt::white, {0xff, 0xb0, 0xd2}, {0x4a, 0x0e, 0x30}}};
	static const DayTone light[] = {{{0x33, 0x69, 0xb4}, Qt::white, {0x0b, 0x3a, 0x75}, Qt::white},
					{{0x21, 0x70, 0x82}, Qt::white, {0x06, 0x3e, 0x49}, Qt::white},
					{{0x6c, 0x56, 0xb0}, Qt::white, {0x35, 0x22, 0x7a}, Qt::white},
					{{0x9c, 0x45, 0x76}, Qt::white, {0x6b, 0x1a, 0x48}, Qt::white}};
	return isLight() ? light[int(hue)] : dark[int(hue)];
}

DayTone dayTone(const QDate &day)
{
	return hueTone(dayHue(day));
}

QList<Hue> boxHues(const QList<QDate> &days)
{
	/* colours a glance could take for one another: the same, blue by violet, violet by rose */
	auto alike = [](Hue a, Hue b) {
		auto pair = [&](Hue x, Hue y) {
			return (a == x && b == y) || (a == y && b == x);
		};
		return a == b || pair(Hue::Sunday, Hue::Weekday) || pair(Hue::Weekday, Hue::Other);
	};
	QList<Hue> out(days.size(), Hue::Weekday);
	for (qsizetype i = days.size() - 1; i >= 0; i--) {
		const QList<Hue> tries = {dayHue(days[i]), Hue::Sunday, Hue::Saturday, Hue::Weekday, Hue::Other};
		for (Hue h : tries)
			if (i == days.size() - 1 || !alike(h, out[i + 1])) {
				out[i] = h;
				break;
			}
	}
	return out;
}

QColor mix(const QColor &under, const QColor &over, double share)
{
	auto part = [share](int a, int b) {
		return int(std::lround(a + (b - a) * share));
	};
	return {part(under.red(), over.red()), part(under.green(), over.green()), part(under.blue(), over.blue())};
}

QColor wash(int alpha)
{
	QColor c = text;
	c.setAlpha(alpha);
	return c;
}

bool isLight()
{
	return lightNow;
}

void applyTheme(bool light)
{
	lightNow = light;
	for (const Swatch &s : swatches())
		*s.color = light ? s.light : s.dark;
	QPalette p;
	p.setColor(QPalette::Window, ground);
	p.setColor(QPalette::WindowText, text);
	p.setColor(QPalette::Base, surface);
	p.setColor(QPalette::AlternateBase, surface2);
	p.setColor(QPalette::Text, text);
	p.setColor(QPalette::Button, control);
	p.setColor(QPalette::ButtonText, text);
	p.setColor(QPalette::Highlight, bt);
	p.setColor(QPalette::HighlightedText, onBt);
	p.setColor(QPalette::ToolTipBase, control);
	p.setColor(QPalette::ToolTipText, text);
	p.setColor(QPalette::PlaceholderText, muted);
	p.setColor(QPalette::Mid, muted);
	p.setColor(QPalette::Disabled, QPalette::Text, muted);
	p.setColor(QPalette::Disabled, QPalette::WindowText, muted);
	p.setColor(QPalette::Disabled, QPalette::ButtonText, muted);
	QApplication::setPalette(p);
	qApp->setStyleSheet(sheet(kSheet));
	for (QWidget *w : QApplication::allWidgets()) {
		if (auto *b = qobject_cast<QPushButton *>(w); b && b->property("glyph").isValid())
			reIcon(b);
		/* inline styles name colours too */
		const QVariant own = w->property("textStyle");
		if (own.isValid())
			w->setStyleSheet(sheet(own.toString().toUtf8().constData()));
	}
	for (QWidget *w : QApplication::topLevelWidgets())
		if (w->isWindow() && w->testAttribute(Qt::WA_WState_Created))
			darkTitleBar(w);
}

QString sheet(const char *withNames)
{
	QString out = QString::fromUtf8(withNames);
	for (const Swatch &s : swatches())
		out.replace(QStringLiteral("{%1}").arg(QLatin1String(s.name)), css(*s.color));
	return sized(out);
}

int textStep()
{
	return stepNow;
}

double textScale()
{
	return kTextFactors[stepNow];
}

int px(int n)
{
	return n >= 10 ? std::max(10, scaled(n)) : scaled(n);
}

namespace {
void resize(QWidget *w)
{
	const QVariant fixed = w->property("textFixed"), least = w->property("textMin");
	if (fixed.isValid()) {
		const QSize s = fixed.toSize();
		if (s.width() > 0)
			w->setFixedWidth(scaled(s.width()));
		if (s.height() > 0)
			w->setFixedHeight(scaled(s.height()));
	}
	if (least.isValid()) {
		const QSize s = least.toSize();
		if (s.width() > 0)
			w->setMinimumWidth(scaled(s.width()));
		if (s.height() > 0)
			w->setMinimumHeight(scaled(s.height()));
	}
}
} // namespace

void fixedSize(QWidget *w, int width, int height)
{
	w->setProperty("textFixed", QSize(width, height));
	resize(w);
}

void minSize(QWidget *w, int width, int height)
{
	w->setProperty("textMin", QSize(width, height));
	resize(w);
}

void style(QWidget *w, const QString &withNames)
{
	w->setProperty("textStyle", withNames);
	w->setStyleSheet(sheet(withNames.toUtf8().constData()));
}

void setTextStep(int step)
{
	stepNow = std::clamp(step, 0, 4);
	QSettings().setValue("textSize", stepNow);
	QFont f = QApplication::font();
	f.setPixelSize(px(14));
	QApplication::setFont(f);
	applyTheme(lightNow);
	for (QWidget *w : QApplication::allWidgets()) {
		resize(w);
		w->updateGeometry();
		w->update();
		QEvent changed{static_cast<QEvent::Type>(TextSizeChanged)};
		QCoreApplication::sendEvent(w, &changed);
	}
}

QString appSheet()
{
	return sheet(kSheet);
}

void install(QApplication &app)
{
	for (const char *w : {"regular", "medium", "semibold", "bold"})
		QFontDatabase::addApplicationFont(QStringLiteral(":/fonts/roboto-flex-%1.ttf").arg(w));
	QFont f(QStringLiteral("Roboto Flex"));
	installFaces();
	stepNow = std::clamp(QSettings().value("textSize", 2).toInt(), 0, 4);
	f.setPixelSize(px(14));
	f.setStyleStrategy(QFont::PreferAntialias);
	app.setFont(f);
	app.setStyle(QStyleFactory::create("Fusion"));
	applySavedTheme();
#if QT_VERSION >= QT_VERSION_CHECK(6, 5, 0)
	QObject::connect(QGuiApplication::styleHints(), &QStyleHints::colorSchemeChanged, &app, [] {
		if (savedTheme() != Theme::System || windowsIsLight() == lightNow)
			return;
		applySavedTheme();
		if (themeFollowed)
			themeFollowed();
	});
#endif
}

void applySavedTheme()
{
	const Theme t = savedTheme();
	applyTheme(t == Theme::Light || (t == Theme::System && windowsIsLight()));
}

void darkTitleBar(QWidget *w)
{
#ifdef Q_OS_WIN
	const BOOL on = lightNow ? FALSE : TRUE;
	/* DWMWA_USE_IMMERSIVE_DARK_MODE: 20, and 19 on Windows 10 before 20H1 */
	if (FAILED(DwmSetWindowAttribute(reinterpret_cast<HWND>(w->winId()), 20, &on, sizeof(on))))
		DwmSetWindowAttribute(reinterpret_cast<HWND>(w->winId()), 19, &on, sizeof(on));
#else
	Q_UNUSED(w);
#endif
}

QPixmap glyph(const QString &name, const QColor &color, int size, qreal dpr)
{
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	QPainter p(&pm);
	p.setRenderHint(QPainter::Antialiasing);
	p.scale(size / 24.0, size / 24.0);
	p.fillPath(glyphPath(name), color);
	return pm;
}

QIcon icon(const QString &name, const QColor &color, int size)
{
	QIcon i;
	i.addPixmap(glyph(name, color, size, 1.0));
	i.addPixmap(glyph(name, color, size, 2.0));
	return i;
}

QLabel *glyphLabel(const QString &name, const QColor &color, int size, QWidget *parent)
{
	auto *l = new QLabel(parent);
	l->setPixmap(glyph(name, color, size, parent ? parent->devicePixelRatioF() * 2 : 2.0));
	l->setFixedSize(size, size);
	return l;
}

QPixmap roundGlyph(const QString &name, const QColor &bg, const QColor &fg, int size, qreal dpr)
{
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	QPainter p(&pm);
	p.setRenderHint(QPainter::Antialiasing);
	p.setPen(Qt::NoPen);
	p.setBrush(bg);
	p.drawEllipse(QRectF(0, 0, size, size));
	const int g = size * 5 / 9;
	p.drawPixmap(QPointF((size - g) / 2.0, (size - g) / 2.0), glyph(name, fg, g, dpr));
	return pm;
}

void dressBox(QMessageBox *box, const QString &glyphName, const QColor &bg, const QColor &fg, QPushButton *main)
{
	/* the roles first: the style sheet reads them when it is put on */
	for (QAbstractButton *b : box->buttons()) {
		if (b->property("k").isNull())
			b->setProperty("k", b == main ? "p" : "o");
		b->setCursor(Qt::PointingHandCursor);
	}
	box->setIconPixmap(roundGlyph(glyphName, bg, fg, 48));
	box->setStyleSheet(appSheet() + sheet(R"(
QMessageBox { background: {surface}; }
QMessageBox QLabel { color: {text2}; font-size: 13px; }
QMessageBox QLabel#qt_msgbox_label { color: {text}; font-size: 17px; font-weight: 700; min-width: 380px; }
QMessageBox QLabel#qt_msgbox_informativelabel { min-width: 380px; }
QMessageBox QPushButton { padding: 0 16px; }
QMessageBox QTextEdit { background: {field}; color: {text}; border: 1px solid {line}; border-radius: 8px; }
)"));
	darkTitleBar(box);
}

QString pinState(bool on)
{
	return on ? QCoreApplication::translate("Kit",
						"On · a new phone or browser must enter it before OBS asks to allow it")
		  : QCoreApplication::translate("Kit", "Off · anyone on the network can ask to connect");
}

QString askNewPin(QWidget *parent, const std::function<void(QDialog *)> &dress)
{
	auto tr = [](const char *s) {
		return QCoreApplication::translate("Kit", s);
	};
	QDialog d(parent);
	d.setWindowTitle(tr("Booth PIN"));
	auto *v = new QVBoxLayout(&d);
	v->setContentsMargins(24, 20, 24, 20);
	v->setSpacing(10);
	v->addWidget(label(tr("Set the booth PIN"), "h1", &d));
	auto *how = label(tr("Four digits. A phone or browser connecting for the first time enters it, then someone "
			     "at OBS still presses Allow. Devices already allowed aren't asked."),
			  "sub13", &d);
	how->setWordWrap(true);
	how->setMaximumWidth(340);
	v->addWidget(how);
	auto field = [&d](const QString &placeholder) {
		auto *e = new QLineEdit(&d);
		e->setValidator(new QRegularExpressionValidator(QRegularExpression("[0-9]{0,4}"), e));
		e->setEchoMode(QLineEdit::Password);
		e->setInputMethodHints(Qt::ImhDigitsOnly);
		e->setMaxLength(4);
		e->setPlaceholderText(placeholder);
		e->setAccessibleName(placeholder);
		style(e, "font-size: 22px; letter-spacing: 8px; padding: 8px 12px;");
		return e;
	};
	QLineEdit *first = field(tr("New PIN"));
	QLineEdit *again = field(tr("The same PIN again"));
	v->addWidget(first);
	v->addWidget(again);
	auto *why = label(QString(), "sub13", &d);
	why->setStyleSheet(QStringLiteral("color: %1; font-weight: 600;").arg(css(rec))); /* readable on both looks */
	v->addWidget(why);
	auto *row = new QHBoxLayout;
	row->addStretch(1);
	auto *cancel = button(tr("Cancel"), "o", &d);
	auto *ok = button(tr("Set PIN"), "p", &d);
	ok->setEnabled(false);
	row->addWidget(cancel);
	row->addWidget(ok);
	v->addLayout(row);
	auto check = [=] {
		const bool full = first->text().size() == 4 && again->text().size() == 4;
		ok->setEnabled(full && first->text() == again->text());
		why->setText(full && first->text() != again->text() ? tr("The two PINs aren't the same.") : QString());
	};
	QObject::connect(first, &QLineEdit::textChanged, &d, check);
	QObject::connect(again, &QLineEdit::textChanged, &d, check);
	QObject::connect(cancel, &QPushButton::clicked, &d, &QDialog::reject);
	QObject::connect(ok, &QPushButton::clicked, &d, &QDialog::accept);
	first->setFocus();
	if (dress)
		dress(&d);
	return d.exec() == QDialog::Accepted ? first->text() : QString();
}

QLabel *label(const QString &t, const char *role, QWidget *parent)
{
	auto *l = new QLabel(t, parent);
	l->setTextFormat(Qt::PlainText);
	if (role && *role)
		l->setProperty("r", role);
	return l;
}

QLabel *pill(const QString &t, const char *kind, QWidget *parent)
{
	auto *l = new QLabel(t, parent);
	l->setTextFormat(Qt::PlainText);
	l->setProperty("pill", kind);
	l->setAlignment(Qt::AlignCenter);
	l->setSizePolicy(QSizePolicy::Fixed, QSizePolicy::Fixed);
	return l;
}

/* a button's icon in the colour of its kind, now: again after a switch between light and dark */
void reIcon(QPushButton *b)
{
	const QString k = b->property("k").toString(), g = b->property("glyph").toString();
	const QColor c = k == "p" ? onBlue : k == "o" ? blue : k == "danger" ? rec : k == "kb" ? text2 : onSec;
	const int size = k == "kb" ? 20 : 18;
	b->setIcon(icon(g, c, size));
	b->setIconSize(QSize(size, size));
}

QPushButton *button(const QString &t, const char *kind, QWidget *parent, const QString &glyphName)
{
	auto *b = new QPushButton(t, parent);
	if (kind && *kind)
		b->setProperty("k", kind);
	b->setCursor(Qt::PointingHandCursor);
	if (!glyphName.isEmpty()) {
		b->setProperty("glyph", glyphName);
		reIcon(b);
	}
	return b;
}

QPushButton *kebab(QWidget *parent)
{
	auto *b = button(QString(), "kb", parent, "more");
	b->setToolTip(QObject::tr("More"));
	return b;
}

QFrame *card(QWidget *parent)
{
	auto *f = new QFrame(parent);
	f->setObjectName("card");
	return f;
}

QFrame *cardHead(QWidget *parent, bool alone)
{
	auto *f = new QFrame(parent);
	f->setObjectName("cardHead");
	if (alone)
		f->setProperty("alone", true);
	return f;
}

QFrame *cardRow(QWidget *parent, bool selected)
{
	auto *f = new QFrame(parent);
	f->setObjectName("cardRow");
	if (selected)
		f->setProperty("sel", true);
	return f;
}

QLabel *avatar(const QString &glyphName, const QColor &bg, const QColor &fg, int size, QWidget *parent)
{
	const qreal dpr = 2.0;
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	{
		QPainter p(&pm);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(bg);
		p.drawEllipse(QRectF(0, 0, size, size));
		const int g = qRound(size * 0.5);
		p.drawPixmap(QPointF((size - g) / 2.0, (size - g) / 2.0), glyph(glyphName, fg, g, dpr));
	}
	auto *l = new QLabel(parent);
	l->setPixmap(pm);
	l->setFixedSize(size, size);
	return l;
}

QWidget *dotLabel(const QString &t, const QColor &dot, QWidget *parent, const QColor &textColor, int size)
{
	auto *w = new QWidget(parent);
	auto *h = new QHBoxLayout(w);
	h->setContentsMargins(0, 0, 0, 0);
	h->setSpacing(8);
	auto *d = new QLabel(w);
	d->setFixedSize(10, 10);
	d->setStyleSheet(QStringLiteral("background: %1; border-radius: 5px;").arg(css(dot)));
	auto *l = new QLabel(t, w);
	style(l, size > 0 ? QStringLiteral("color: %1; font-size: %2px;").arg(css(textColor)).arg(size)
			  : QStringLiteral("color: %1;").arg(css(textColor)));
	h->addWidget(d);
	h->addWidget(l);
	return w;
}

void clear(QLayout *layout)
{
	if (!layout)
		return;
	while (QLayoutItem *i = layout->takeAt(0)) {
		if (QWidget *w = i->widget()) {
			w->hide();
			w->deleteLater();
		}
		if (QLayout *l = i->layout())
			clear(l);
		delete i;
	}
}

QLabel *initialAvatar(const QString &name, const QString &key, int size, QWidget *parent)
{
	const QColor *pairs[][2] = {{&lvSession, &lvSessionInk},
				    {&lvClip, &lvClipInk},
				    {&okBg, &ok},
				    {&waitBg, &amber},
				    {&redBg, &rec}};
	const auto &pair = pairs[qHash(key.isEmpty() ? name : key) % 5];
	const QString letter = name.trimmed().isEmpty() ? QStringLiteral("?") : name.trimmed().left(1).toUpper();
	const qreal dpr = 2.0;
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	{
		QPainter p(&pm);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(*pair[0]);
		p.drawEllipse(QRectF(0, 0, size, size));
		QFont f = QApplication::font();
		f.setPixelSize(size * 4 / 9);
		f.setWeight(QFont::DemiBold);
		p.setFont(f);
		p.setPen(*pair[1]);
		p.drawText(QRectF(0, 0, size, size), Qt::AlignCenter, letter);
	}
	auto *l = new QLabel(parent);
	l->setPixmap(pm);
	l->setFixedSize(size, size);
	l->setAccessibleName(name);
	return l;
}

QLineEdit *searchField(const QString &placeholder, QWidget *parent)
{
	auto *e = new QLineEdit(parent);
	e->setObjectName("search");
	e->setPlaceholderText(placeholder);
	e->setAccessibleName(placeholder);
	e->setClearButtonEnabled(true);
	e->addAction(icon("search", muted, 18), QLineEdit::LeadingPosition);
	return e;
}

void repolish(QWidget *w)
{
	w->style()->unpolish(w);
	w->style()->polish(w);
	w->update();
}

void flash(QWidget *w, int ms)
{
	if (!w)
		return;
	w->setProperty("lit", true);
	repolish(w);
	QTimer::singleShot(ms, w, [w] {
		w->setProperty("lit", false);
		repolish(w);
	});
}

Segmented::Segmented(const QStringList &labels, QWidget *parent) : QWidget(parent)
{
	auto *h = new QHBoxLayout(this);
	h->setContentsMargins(0, 0, 0, 0);
	h->setSpacing(4);
	for (int i = 0; i < labels.size(); i++) {
		auto *b = button(labels[i], "seg", this);
		b->setCheckable(true);
		b->setAutoExclusive(true);
		b->setFocusPolicy(Qt::TabFocus);
		connect(b, &QPushButton::clicked, this, [this, i] { emit picked(i); });
		keys << b;
		h->addWidget(b);
	}
	setSizePolicy(QSizePolicy::Fixed, QSizePolicy::Fixed);
}

void Segmented::setChosen(int i)
{
	if (QPushButton *b = keys.value(i))
		b->setChecked(true);
}

int Segmented::chosen() const
{
	for (int i = 0; i < keys.size(); i++)
		if (keys[i]->isChecked())
			return i;
	return -1;
}

/* ---- an amount on a slider ---- */

namespace {
constexpr int kKnob = 10, kEdge = kKnob + 4; /* the knob's radius, and the room for its ring */
}

StepTrack::StepTrack(QWidget *parent) : QSlider(Qt::Horizontal, parent)
{
	setPageStep(1);
	setCursor(Qt::PointingHandCursor);
	setFocusPolicy(Qt::StrongFocus);
	setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Fixed);
}

void StepTrack::setStep(int i)
{
	kept = i;
	setValue(i);
	kept = value();
}

void StepTrack::pick(int i)
{
	setValue(i);
	commit();
}

void StepTrack::commit()
{
	if (value() == kept)
		return;
	kept = value();
	emit picked(kept);
}

int StepTrack::stepAt(const QPointF &at) const
{
	const double share = (at.x() - kEdge) / std::max(1, width() - 2 * kEdge);
	return qRound(std::clamp(share, 0.0, 1.0) * (maximum() - minimum())) + minimum();
}

void StepTrack::mousePressEvent(QMouseEvent *e)
{
	if (e->button() != Qt::LeftButton)
		return;
	setSliderDown(true);
	setValue(stepAt(e->position()));
}

void StepTrack::mouseMoveEvent(QMouseEvent *e)
{
	if (isSliderDown())
		setValue(stepAt(e->position()));
}

void StepTrack::mouseReleaseEvent(QMouseEvent *e)
{
	if (e->button() != Qt::LeftButton || !isSliderDown())
		return;
	setSliderDown(false);
	commit();
}

void StepTrack::keyReleaseEvent(QKeyEvent *e)
{
	if (!e->isAutoRepeat() && !isSliderDown())
		commit();
	QSlider::keyReleaseEvent(e);
}

void StepTrack::wheelEvent(QWheelEvent *e)
{
	e->ignore(); /* the page scrolls; a value is never changed by scrolling past it */
}

void StepTrack::focusInEvent(QFocusEvent *e)
{
	keyFocus = e->reason() == Qt::TabFocusReason || e->reason() == Qt::BacktabFocusReason ||
		   e->reason() == Qt::ShortcutFocusReason;
	QSlider::focusInEvent(e);
}

void StepTrack::focusOutEvent(QFocusEvent *e)
{
	setSliderDown(false);
	commit();
	QSlider::focusOutEvent(e);
}

void StepTrack::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const double y = height() / 2.0, run = width() - 2.0 * kEdge;
	const int steps = std::max(1, maximum() - minimum());
	const double x = kEdge + run * (value() - minimum()) / steps;
	p.setPen(Qt::NoPen);
	p.setBrush(control);
	p.drawRoundedRect(QRectF(kEdge - 4, y - 4, run + 8, 8), 4, 4);
	p.setBrush(blue);
	p.drawRoundedRect(QRectF(kEdge - 4, y - 4, x - kEdge + 8, 8), 4, 4);
	for (int i = 0; i <= steps; i++) {
		const double at = kEdge + run * i / steps;
		p.setBrush(at <= x ? onBlue : muted);
		p.drawEllipse(QPointF(at, y), 2, 2);
	}
	p.setBrush(blue);
	p.drawEllipse(QPointF(x, y), kKnob, kKnob);
	if (hasFocus() && keyFocus)
		focusRing(p, QRectF(x - kEdge, y - kEdge, 2 * kEdge, 2 * kEdge), kEdge);
}

AmountSlider::AmountSlider(const QString &name, const QStringList &stepWords, const QString &low, const QString &high,
			   QWidget *parent)
	: QWidget(parent),
	  words(stepWords)
{
	auto *v = new QVBoxLayout(this);
	v->setContentsMargins(0, 0, 0, 0);
	v->setSpacing(2);
	auto *top = new QHBoxLayout;
	top->setSpacing(16);
	nameLabel = label(name, "b14", this);
	nameLabel->setWordWrap(true);
	valueLabel = label(QString(), "value", this);
	top->addWidget(nameLabel, 1);
	top->addWidget(valueLabel, 0, Qt::AlignTop);
	v->addLayout(top);
	subLabel = label(QString(), "sub", this);
	subLabel->setWordWrap(true);
	v->addWidget(subLabel);
	track = new StepTrack(this);
	track->setRange(0, int(words.size()) - 1);
	track->setAccessibleName(name);
	v->addWidget(track);
	auto *ends = new QHBoxLayout;
	ends->setContentsMargins(kEdge - kKnob, 0, kEdge - kKnob, 0);
	ends->addWidget(label(low, "muted", this));
	ends->addStretch(1);
	ends->addWidget(label(high, "muted", this));
	v->addLayout(ends);
	say(words.value(0));
	connect(track, &QSlider::valueChanged, this, [this](int i) {
		say(words.value(i));
		QAccessibleValueChangeEvent changed(track, i);
		QAccessible::updateAccessibility(&changed);
		emit moved(i);
	});
	connect(track, &StepTrack::picked, this, &AmountSlider::picked);
}

void AmountSlider::say(const QString &text)
{
	valueLabel->setText(text);
	track->setProperty("words", text);
	track->setAccessibleDescription(text); /* Windows reads this with the name */
}

void AmountSlider::setStep(int i, const QString &said)
{
	track->setStep(i);
	say(said.isEmpty() ? words.value(track->value()) : said);
	emit moved(track->value());
}

void AmountSlider::addBelow(QWidget *w)
{
	static_cast<QVBoxLayout *>(layout())->addWidget(w);
}

/* ---- switch ---- */

Toggle::Toggle(QWidget *parent) : QAbstractButton(parent)
{
	setCheckable(true);
	setCursor(Qt::PointingHandCursor);
	setFixedSize(52, 32);
}

void Toggle::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const QRectF r(1, 1, 50, 30);
	const bool on = isChecked();
	p.setOpacity(isEnabled() ? 1.0 : 0.55);
	p.setPen(on ? Qt::NoPen : QPen(outline, 2));
	p.setBrush(on ? blue : control);
	p.drawRoundedRect(r.adjusted(on ? 0 : 1, on ? 0 : 1, on ? 0 : -1, on ? 0 : -1), 15, 15);
	p.setPen(Qt::NoPen);
	if (on) {
		p.setBrush(onBlue);
		p.drawEllipse(QPointF(r.right() - 15, r.center().y()), 12, 12);
	} else {
		p.setBrush(outline);
		p.drawEllipse(QPointF(r.left() + 15, r.center().y()), 8, 8);
	}
	if (underMouse() && isEnabled()) {
		p.setBrush(wash(20));
		p.drawRoundedRect(r, 15, 15);
	}
	if (hasFocus() && keyFocus)
		focusRing(p, QRectF(rect()), 16);
}

void Toggle::focusInEvent(QFocusEvent *e)
{
	keyFocus = e->reason() == Qt::TabFocusReason || e->reason() == Qt::BacktabFocusReason ||
		   e->reason() == Qt::ShortcutFocusReason;
	QAbstractButton::focusInEvent(e);
}

void NavItem::focusInEvent(QFocusEvent *e)
{
	keyFocus = e->reason() == Qt::TabFocusReason || e->reason() == Qt::BacktabFocusReason ||
		   e->reason() == Qt::ShortcutFocusReason;
	QAbstractButton::focusInEvent(e);
}

/* ---- side bar entry ---- */

NavItem::NavItem(const QString &g, const QString &t, QWidget *parent) : QAbstractButton(parent), glyphName(g)
{
	setText(t);
	setCheckable(true);
	setAutoExclusive(true);
	setCursor(Qt::PointingHandCursor);
	fixedSize(this, 0, 44);
	setAccessibleName(t);
}

void NavItem::setCount(int n)
{
	count = n;
	/* read with its name */
	const QString said = n > 0 ? QStringLiteral("%1, %2").arg(text()).arg(n) : text();
	if (said != accessibleName())
		setAccessibleName(said);
	update();
}

void NavItem::setCompact(bool on)
{
	compact = on;
	setToolTip(on ? text() : QString());
	updateGeometry();
	update();
}

void NavItem::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const bool on = isChecked();
	if (on || underMouse()) {
		p.setPen(Qt::NoPen);
		p.setBrush(on ? sec : wash(12));
		p.drawRoundedRect(QRectF(rect()), 22, 22);
	}
	const QColor fg = on ? onSec : text2;
	if (compact) {
		/* the icon alone, the count as a small bubble on its corner */
		p.drawPixmap((width() - 20) / 2, (height() - 20) / 2, glyph(glyphName, fg, 20, devicePixelRatioF()));
		if (count > 0) {
			QFont cf = font();
			cf.setPixelSize(px(10));
			cf.setWeight(QFont::Bold);
			p.setFont(cf);
			const QRectF c(width() / 2.0 + 4, 4, 16, 16);
			p.setPen(Qt::NoPen);
			p.setBrush(bt);
			p.drawEllipse(c);
			p.setPen(onBt);
			p.drawText(c, Qt::AlignCenter, count > 9 ? QStringLiteral("9+") : QString::number(count));
		}
		if (hasFocus() && keyFocus)
			focusRing(p, QRectF(rect()), 22);
		return;
	}
	p.drawPixmap(14, (height() - 20) / 2,
		     glyph(glyphName, fg, 20, devicePixelRatioF())); // the mock-up's .nv: 20 px icon, 12 px gap
	QFont f = font();
	f.setPixelSize(px(14));
	f.setWeight(on ? QFont::Bold : QFont::Medium);
	p.setFont(f);
	p.setPen(fg);
	p.drawText(QRect(46, 0, width() - 46 - (count > 0 ? px(50) : 8), height()), Qt::AlignVCenter | Qt::AlignLeft,
		   text());
	if (count > 0) {
		QFont cf = font();
		cf.setPixelSize(px(12));
		cf.setWeight(QFont::Bold);
		p.setFont(cf);
		const QString n = QString::number(count);
		const int w = std::max(px(24), QFontMetrics(cf).horizontalAdvance(n) + 16);
		const QRectF c(width() - 14 - w, (height() - px(18)) / 2.0, w, px(18));
		p.setPen(Qt::NoPen);
		p.setBrush(on ? bt : Kit::control);
		p.drawRoundedRect(c, 10, 10);
		p.setPen(on ? onBt : Kit::text);
		p.drawText(c, Qt::AlignCenter, n);
	}
	if (hasFocus() && keyFocus)
		focusRing(p, QRectF(rect()), 22);
}

/* ---- the editors' keys ---- */

void focusRing(QPainter &p, const QRectF &r, qreal radius)
{
	p.save();
	p.setBrush(Qt::NoBrush);
	p.setPen(QPen(text, 2));
	p.drawRoundedRect(r.adjusted(1, 1, -1, -1), radius, radius);
	p.restore();
}

ToolKey::ToolKey(const QString &glyphOf, const QString &label, const QString &keyCap, QWidget *parent)
	: QAbstractButton(parent),
	  glyphName(glyphOf),
	  key(keyCap)
{
	setText(label);
	setCursor(Qt::PointingHandCursor);
	setFocusPolicy(Qt::TabFocus); /* a click doesn't take the keys from the editor */
	setSizePolicy(QSizePolicy::Fixed, QSizePolicy::Fixed);
}

void ToolKey::setMain(bool on)
{
	main = on;
	update();
}

void ToolKey::setGlyph(const QString &name)
{
	glyphName = name;
	update();
}

void ToolKey::setKey(const QString &k)
{
	key = k;
	updateGeometry();
	update();
}

void ToolKey::setTint(Tint t)
{
	tint = t;
	updateGeometry();
	update();
}

void ToolKey::setCan(bool on)
{
	if (possible == on)
		return;
	possible = on;
	setAccessibleDescription(on ? QString() : QCoreApplication::translate("Kit", "Not possible here"));
	update();
}

QSize ToolKey::sizeHint() const
{
	QFont f = font();
	f.setPixelSize(px(13));
	f.setWeight(QFont::Medium); /* as it is drawn */
	const QFontMetrics fm(f);
	const int capW = key.isEmpty() ? 0 : fm.horizontalAdvance(key) + 10;
	const int w = std::max(64, fm.horizontalAdvance(text()) + capW + 24);
	if (tint != Tint::None)
		return {std::max(px(132), w + 16), 46 + px(18)};
	return {w, 38 + px(18)};
}

void ToolKey::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const QRectF r = QRectF(rect()).adjusted(1, 1, -1, -1);
	const bool on = isEnabled();
	const bool big = tint != Tint::None;
	if (big) {
		const QColor ground = tint == Tint::Blue ? bt : redBg;
		p.setOpacity(on && possible ? 1.0 : 0.45);
		p.setPen(main ? QPen(rec, 2) : Qt::NoPen);
		p.setBrush(isDown() || (on && underMouse()) ? mix(ground, Kit::text, 0.1) : ground);
		p.drawRoundedRect(r, 18, 18);
	} else if (main || isDown() || (on && underMouse())) {
		p.setPen(Qt::NoPen);
		p.setBrush(main ? (isDown() || underMouse() ? blueHover : blue) : wash(isDown() ? 24 : 14));
		p.drawRoundedRect(r, 14, 14);
	}
	const QColor fg = tint == Tint::Blue ? onBt : tint == Tint::Red ? rec : !on ? muted : main ? onBlue : Kit::text;
	const int icon = big ? 26 : 22, down = big ? 10 : 6;
	p.drawPixmap(QPointF((width() - icon) / 2.0, down), glyph(glyphName, fg, icon, devicePixelRatioF()));
	QFont f = font();
	f.setPixelSize(px(13));
	f.setWeight(QFont::Medium);
	p.setFont(f);
	const QFontMetrics fm(f);
	const int capW = key.isEmpty() ? 0 : fm.horizontalAdvance(key) + 10;
	const int tw = std::min(fm.horizontalAdvance(text()), width() - capW - 8);
	const qreal x = (width() - tw - capW) / 2.0;
	p.setPen(fg);
	p.drawText(QRectF(x, down + icon + 4, tw + 2, px(18)), Qt::AlignLeft | Qt::AlignVCenter,
		   fm.elidedText(text(), Qt::ElideRight, tw + 2)); /* + 2: the advance is rounded down */
	if (!key.isEmpty()) {
		/* the key that does the same, in a small key cap */
		const QRectF cap(x + tw + 4, down + icon + 5, capW - 4, px(16));
		QColor edge = fg;
		edge.setAlpha(140);
		p.setPen(QPen(edge, 1));
		p.setBrush(Qt::NoBrush);
		p.drawRoundedRect(cap.adjusted(0.5, 0.5, -0.5, -0.5), 3, 3);
		QFont kf = f;
		kf.setPixelSize(px(11));
		p.setFont(kf);
		p.drawText(cap, Qt::AlignCenter, key);
	}
	p.setOpacity(1);
	if (hasFocus())
		focusRing(p, QRectF(rect()), big ? 19 : 15);
}

RoundKey::RoundKey(const QString &glyphOf, const QString &name, int size, bool isFilled, QWidget *parent)
	: QAbstractButton(parent),
	  glyphName(glyphOf),
	  diameter(size),
	  filled(isFilled)
{
	setText(name);
	setAccessibleName(name);
	setToolTip(name);
	setCursor(Qt::PointingHandCursor);
	setFocusPolicy(Qt::TabFocus);
	setFixedSize(size, size);
}

void RoundKey::setGlyph(const QString &name)
{
	glyphName = name;
	update();
}

void RoundKey::setBadge(const QString &b)
{
	badge = b;
	update();
}

void RoundKey::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const QRectF r = QRectF(rect()).adjusted(1, 1, -1, -1);
	const bool on = isEnabled();
	if (filled || isDown() || (on && underMouse())) {
		p.setPen(Qt::NoPen);
		p.setBrush(filled ? (!on                        ? control
				     : isDown() || underMouse() ? blueHover
								: blue)
				  : wash(isDown() ? 24 : 14));
		p.drawEllipse(r);
	}
	const QColor fg = !on ? muted : filled ? onBlue : Kit::text;
	const int g = filled ? diameter / 2 : std::min(24, diameter - 16);
	p.drawPixmap(QPointF((width() - g) / 2.0, (height() - g) / 2.0), glyph(glyphName, fg, g, devicePixelRatioF()));
	if (!badge.isEmpty()) {
		/* "5" inside the round arrow of Back 5 s and On 5 s */
		QFont f = font();
		f.setPixelSize(std::max(8, g * 3 / 8));
		f.setWeight(QFont::Bold);
		p.setFont(f);
		p.setPen(fg);
		p.drawText(QRectF((width() - g) / 2.0, (height() - g) / 2.0 + g * 0.12, g, g), Qt::AlignCenter, badge);
	}
	if (hasFocus())
		focusRing(p, QRectF(rect()), height() / 2.0);
}

/* ---- progress ---- */

Progress::Progress(QWidget *parent) : QWidget(parent)
{
	setFixedHeight(4);
	setAccessibleName(QCoreApplication::translate("Kit", "Progress"));
	setProperty("now", 0);
	setProperty("min", 0);
	setProperty("max", 100);
}

void Progress::setValue(double v)
{
	value = v;
	const int now = qRound(std::clamp(v, 0.0, 1.0) * 100);
	if (now != property("now").toInt()) {
		setProperty("now", now);
		QAccessibleValueChangeEvent changed(this, now);
		QAccessible::updateAccessibility(&changed);
	}
	update();
}

void Progress::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	p.setPen(Qt::NoPen);
	p.setBrush(control);
	p.drawRoundedRect(QRectF(rect()), 2, 2);
	p.setBrush(blue);
	p.drawRoundedRect(QRectF(0, 0, width() * std::clamp(value, 0.0, 1.0), height()), 2, 2);
}

/* ---- screen readers ---- */

namespace {
/* shown, or about to be: not hidden on purpose */
bool shows(const QWidget *w, const QWidget *row)
{
	for (; w && w != row; w = w->parentWidget())
		if (w->isHidden() && w->testAttribute(Qt::WA_WState_ExplicitShowHide))
			return false;
	return true;
}

/* what the row shows in words: its lines ([sentences]: those that wrap, such as why a video
 * didn't work), with a picture's own words ("said": a clip's length) after the first */
QString rowWords(const QWidget *row, bool sentences)
{
	QStringList lines, pictured;
	for (const QWidget *w : row->findChildren<QWidget *>()) {
		if (!shows(w, row))
			continue;
		if (const QString said = w->property("said").toString(); !said.isEmpty() && !sentences)
			pictured << said;
		const auto *l = qobject_cast<const QLabel *>(w);
		if (l && l->wordWrap() == sentences && !l->text().isEmpty())
			lines << QString(l->text()).replace(QStringLiteral(" · "), QStringLiteral(", "));
	}
	for (qsizetype i = 0; i < pictured.size(); i++)
		lines.insert(std::min(lines.size(), i + 1), pictured[i]);
	return lines.join(QStringLiteral(", "));
}

class RowFace : public QAccessibleWidget {
public:
	explicit RowFace(QWidget *w) : QAccessibleWidget(w, QAccessible::Button) {}
	QAccessible::Role role() const override { return pressable() ? QAccessible::Button : QAccessible::ListItem; }
	QAccessible::State state() const override
	{
		QAccessible::State s = QAccessibleWidget::state();
		s.focusable = true;
		s.selectable = true;
		s.selected = widget()->property("sel").toBool();
		if (const QVariant open = widget()->property("expanded"); open.isValid()) {
			s.expandable = true;
			s.expanded = open.toBool();
			s.collapsed = !open.toBool();
		}
		return s;
	}
	QString text(QAccessible::Text t) const override
	{
		if (t == QAccessible::Name && widget()->accessibleName().isEmpty())
			return rowWords(widget(), false);
		if (t == QAccessible::Description && widget()->accessibleDescription().isEmpty())
			return rowWords(widget(), true);
		return QAccessibleWidget::text(t);
	}
	/* only what holds a key: the words are in the row's own name */
	int childCount() const override { return int(keys().size()); }
	QAccessibleInterface *child(int i) const override
	{
		QWidget *w = keys().value(i);
		return w ? QAccessible::queryAccessibleInterface(w) : nullptr;
	}
	int indexOfChild(const QAccessibleInterface *c) const override
	{
		return c ? int(keys().indexOf(qobject_cast<QWidget *>(c->object()))) : -1;
	}
	QStringList actionNames() const override
	{
		return QStringList{pressAction()} + QAccessibleWidget::actionNames();
	}
	void doAction(const QString &name) override
	{
		if (name != pressAction())
			return QAccessibleWidget::doAction(name);
		/* just what Enter does */
		QKeyEvent enter(QEvent::KeyPress, Qt::Key_Return, Qt::NoModifier);
		QCoreApplication::sendEvent(widget(), &enter);
	}
	void *interface_cast(QAccessible::InterfaceType t) override
	{
		if (t == QAccessible::ActionInterface && !pressable())
			return nullptr;
		return QAccessibleWidget::interface_cast(t);
	}

private:
	bool pressable() const { return widget()->property("accRow").toBool(); }
	QList<QWidget *> keys() const
	{
		QList<QWidget *> out;
		for (QWidget *c : widget()->findChildren<QWidget *>(QString(), Qt::FindDirectChildrenOnly))
			if (!c->isWindow() && (qobject_cast<QAbstractButton *>(c) || c->findChild<QAbstractButton *>()))
				out << c;
		return out;
	}
};

/* a drawn bar or the timeline: its place is in its "now", "min" and "max" properties */
class ValueFace : public QAccessibleWidget, public QAccessibleValueInterface {
public:
	ValueFace(QWidget *w, QAccessible::Role role) : QAccessibleWidget(w, role) {}
	void *interface_cast(QAccessible::InterfaceType t) override
	{
		if (t == QAccessible::ValueInterface)
			return static_cast<QAccessibleValueInterface *>(this);
		return QAccessibleWidget::interface_cast(t);
	}
	QVariant currentValue() const override { return widget()->property("now"); }
	void setCurrentValue(const QVariant &) override {}
	QVariant maximumValue() const override { return widget()->property("max"); }
	QVariant minimumValue() const override { return widget()->property("min"); }
	QVariant minimumStepSize() const override { return 1; }
};

/* an AmountSlider's track: its value said in its words */
class SliderFace : public QAccessibleWidget, public QAccessibleValueInterface {
public:
	explicit SliderFace(QWidget *w) : QAccessibleWidget(w, QAccessible::Slider) {}
	void *interface_cast(QAccessible::InterfaceType t) override
	{
		if (t == QAccessible::ValueInterface)
			return static_cast<QAccessibleValueInterface *>(this);
		return QAccessibleWidget::interface_cast(t);
	}
	QString text(QAccessible::Text t) const override
	{
		if (t == QAccessible::Value)
			return widget()->property("words").toString();
		return QAccessibleWidget::text(t);
	}
	QVariant currentValue() const override { return track()->value(); }
	void setCurrentValue(const QVariant &v) override { track()->pick(v.toInt()); }
	QVariant maximumValue() const override { return track()->maximum(); }
	QVariant minimumValue() const override { return track()->minimum(); }
	QVariant minimumStepSize() const override { return 1; }

private:
	StepTrack *track() const { return static_cast<StepTrack *>(widget()); }
};

/* a date's heading on Sessions: said as one heading, with its name */
class HeadingFace : public QAccessibleWidget {
public:
	explicit HeadingFace(QWidget *w) : QAccessibleWidget(w, QAccessible::Heading) {}
	int childCount() const override { return 0; }
	QAccessibleInterface *child(int) const override { return nullptr; }
};

QAccessibleInterface *faceFor(const QString &className, QObject *o)
{
	auto *w = qobject_cast<QWidget *>(o);
	if (!w)
		return nullptr;
	if (w->property("dateHeading").isValid())
		return new HeadingFace(w);
	if (w->property("accRow").isValid())
		return new RowFace(w);
	if (className == QLatin1String("Kit::StepTrack"))
		return new SliderFace(w);
	if (className == QLatin1String("Kit::Progress"))
		return new ValueFace(w, QAccessible::ProgressBar);
	if (className == QLatin1String("TimelineView"))
		return new ValueFace(w, QAccessible::Slider);
	return nullptr;
}
} // namespace

void sayRow(QWidget *row)
{
	const QString words = rowWords(row, false);
	if (words != row->accessibleName())
		row->setAccessibleName(words); /* Qt tells the screen reader */
	row->setAccessibleDescription(rowWords(row, true));
}

void installFaces()
{
	QAccessible::installFactory(faceFor);
}
} // namespace Kit
