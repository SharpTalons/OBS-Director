/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "qr-image.hpp"
#include "third-party/qrcodegen/qrcodegen.hpp"

#include <QPainter>

QPixmap qrPixmap(const QString &text, int size, qreal dpr)
{
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::white);
	if (text.isEmpty())
		return pm;
	const qrcodegen::QrCode qr =
		qrcodegen::QrCode::encodeText(text.toUtf8().constData(), qrcodegen::QrCode::Ecc::MEDIUM);
	const int n = qr.getSize(), border = 4;
	const qreal cell = qreal(size) / (n + 2 * border);
	QPainter p(&pm);
	p.setPen(Qt::NoPen);
	p.setBrush(Qt::black);
	for (int y = 0; y < n; y++)
		for (int x = 0; x < n; x++)
			if (qr.getModule(x, y))
				p.drawRect(QRectF((x + border) * cell, (y + border) * cell, cell + 0.02, cell + 0.02));
	return pm;
}
