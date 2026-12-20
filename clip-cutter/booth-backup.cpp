#include "booth-backup.hpp"
#include "booth-lists.hpp"

#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QDirIterator>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QSaveFile>
#include <QStandardPaths>

namespace {
const char *kKind = "obs-director-backup";
const char *kSuffix = ".obsdbackup";
const qint64 kMaxFile = 4 * 1024 * 1024;

/* the folders and files worth keeping, relative to the booth folder */
bool worthKeeping(const QString &rel)
{
	if (!rel.endsWith(".json"))
		return false;
	if (!rel.contains('/'))
		return true; /* users.json, pin.json, requests.json, plugin-config.json */
	if (rel == "cutter/settings.json")
		return true;
	for (const char *dir : {"lists/", "users/", "cutter/jobs/", "cutter/status/"})
		if (rel.startsWith(QLatin1String(dir)))
			return true;
	return false;
}

/* a relative path from a backup that stays inside the booth folder */
bool safeRel(const QString &rel)
{
	if (rel.isEmpty() || rel.startsWith('/') || rel.contains('\\') || rel.contains(':'))
		return false;
	for (const QString &part : rel.split('/'))
		if (part.isEmpty() || part == "." || part == "..")
			return false;
	return worthKeeping(rel);
}
} // namespace

namespace BoothBackup {

QString defaultFolder()
{
	return QDir(QStandardPaths::writableLocation(QStandardPaths::DocumentsLocation))
		.filePath("OBS Director backups");
}

QString make(const QString &folder, QString *error)
{
	const QDir root(BoothFiles::root());
	QJsonObject files;
	QDirIterator it(root.path(), {"*.json"}, QDir::Files, QDirIterator::Subdirectories);
	while (it.hasNext()) {
		const QString path = it.next();
		const QString rel = root.relativeFilePath(path);
		if (!worthKeeping(rel) || QFileInfo(path).size() > kMaxFile)
			continue;
		QFile f(path);
		if (f.open(QIODevice::ReadOnly))
			files[rel] = QString::fromUtf8(f.readAll());
	}
	QJsonObject o;
	o["kind"] = kKind;
	o["version"] = QCoreApplication::applicationVersion();
	o["made"] = QDateTime::currentMSecsSinceEpoch();
	o["files"] = files;

	if (!QDir().mkpath(folder)) {
		if (error)
			*error = QCoreApplication::translate("Backup", "Couldn't make the folder %1.").arg(folder);
		return {};
	}
	const QString name =
		"OBS Director backup " + QDateTime::currentDateTime().toString("yyyy-MM-dd HHmm") + kSuffix;
	const QString path = QDir(folder).filePath(name);
	QSaveFile out(path);
	if (!out.open(QIODevice::WriteOnly) || out.write(QJsonDocument(o).toJson(QJsonDocument::Compact)) < 0 ||
	    !out.commit()) {
		if (error)
			*error = QCoreApplication::translate("Backup", "Couldn't write to %1.").arg(folder);
		return {};
	}
	prune(folder);
	return path;
}

bool restore(const QString &file, QString *error)
{
	QFile f(file);
	const QJsonObject o = f.open(QIODevice::ReadOnly) ? QJsonDocument::fromJson(f.readAll()).object()
							  : QJsonObject();
	if (o.value("kind").toString() != kKind) {
		if (error)
			*error = QCoreApplication::translate("Backup", "That file isn't an OBS Director backup.");
		return false;
	}
	const QDir root(BoothFiles::root());
	const QJsonObject files = o.value("files").toObject();
	int failed = 0;
	for (auto i = files.begin(); i != files.end(); ++i) {
		if (!safeRel(i.key()))
			continue;
		const QString path = root.filePath(i.key());
		QDir().mkpath(QFileInfo(path).path());
		QSaveFile out(path);
		if (!out.open(QIODevice::WriteOnly) || out.write(i.value().toString().toUtf8()) < 0 || !out.commit())
			failed++;
	}
	if (failed && error)
		*error = QCoreApplication::translate("Backup", "%n file(s) couldn't be put back.", nullptr, failed);
	return failed == 0;
}

QStringList list(const QString &folder)
{
	QStringList out;
	const QFileInfoList found = QDir(folder).entryInfoList({QString("*") + kSuffix}, QDir::Files, QDir::Time);
	for (const QFileInfo &fi : found)
		out << fi.filePath();
	return out;
}

void prune(const QString &folder, int keep)
{
	const QStringList all = list(folder);
	for (int i = keep; i < all.size(); i++)
		QFile::remove(all[i]);
}

bool boothIsEmpty()
{
	const QDir root(BoothFiles::root());
	return !QFile::exists(root.filePath("cutter/settings.json")) && !QFile::exists(root.filePath("users.json")) &&
	       !QFile::exists(root.filePath("plugin-config.json"));
}

} // namespace BoothBackup
