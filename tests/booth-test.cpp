/*
OBS Director: tests for the booth list and video requests (src/booth-lists.*), plain Qt. Run by CI
(.github/workflows/plugin-tests.yaml):

  g++ -std=c++17 -fPIC -Isrc $(pkg-config --cflags Qt6Core) tests/booth-test.cpp \
      src/booth-lists.cpp $(pkg-config --libs Qt6Core) -o booth-test && ./booth-test
*/
#include "booth-lists.hpp"
#include <QCoreApplication>
#include <QDir>
#include <QDateTime>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QLockFile>
#include <QProcess>
#include <QThread>
#include <QTemporaryDir>
#include <atomic>
#include <cstdio>
#include <memory>
#ifdef Q_OS_UNIX
#include <csignal>
#include <sys/resource.h>
#endif
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)

static QJsonObject clip(const char *id, qint64 from, qint64 to, const char *title = "")
{
	return QJsonObject{{"id", id}, {"from", from}, {"to", to}, {"title", title}};
}
static QJsonObject find(const QJsonObject &list, const char *id)
{
	for (const QJsonValue &v : list.value("clips").toArray())
		if (v.toObject().value("id").toString() == id)
			return v.toObject();
	return {};
}

/* what ffprobe says of a video stream, as CutterEngine asks it */
static QByteArray probed(int w, int h, const char *rate, int turned = 0, const char *average = "0/0")
{
	QJsonObject v{{"codec_type", "video"},
		      {"width", w},
		      {"height", h},
		      {"r_frame_rate", rate},
		      {"avg_frame_rate", average}};
	if (turned)
		v["side_data_list"] = QJsonArray{QJsonObject{{"rotation", turned}}};
	return QJsonDocument(QJsonObject{{"streams", QJsonArray{QJsonObject{{"codec_type", "audio"}}, v}}}).toJson();
}

/* OBS closing says so: old enough for every reader at once, an older PC app too */
static void testClosedState()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	BoothLists b;
	b.writeState(true, true, true);
	CHECK(BoothFiles::readJson(BoothFiles::stateFile()).value("at").toInteger() > 0);
	b.writeClosed();
	const QJsonObject s = BoothFiles::readJson(BoothFiles::stateFile());
	CHECK(s.contains("at") && s.value("at").toInteger() == 0);
	CHECK(!s.value("recording").toBool() && !s.value("streaming").toBool() && !s.value("paused").toBool());
}

/* the picture's size, video.fetch's sizes and the files beside a recording */
static void testVideoAndClipFiles()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());

	QJsonObject v = BoothFiles::videoOf(probed(1920, 1080, "30000/1001"));
	CHECK(v.value("w").toInt() == 1920 && v.value("h").toInt() == 1080);
	CHECK(v.value("fps").toDouble() == 29.97);
	CHECK(v.value("fpsNum").toInt() == 30000 && v.value("fpsDen").toInt() == 1001);
	CHECK(!v.contains("bytes"));
	CHECK(BoothFiles::videoOf(probed(640, 480, "24000/1001")).value("fps").toDouble() == 23.976);
	v = BoothFiles::videoOf(probed(1920, 1080, "30/1", -90)); /* filmed upright, stored on its side */
	CHECK(v.value("w").toInt() == 1080 && v.value("h").toInt() == 1920);
	CHECK(BoothFiles::videoOf(probed(1920, 1080, "30/1", 180)).value("w").toInt() == 1920);
	v = BoothFiles::videoOf(probed(1280, 720, "1000/1", 0, "50/1")); /* a time base, not a rate */
	CHECK(v.value("fpsNum").toInt() == 50 && v.value("fpsDen").toInt() == 1);
	CHECK(BoothFiles::videoOf(probed(0, 0, "30/1")).isEmpty());
	CHECK(BoothFiles::videoOf(probed(1280, 720, "0/0")).isEmpty());
	CHECK(BoothFiles::videoOf("not yet readable").isEmpty());

	for (int size : {1440, 1080, 720, 480, 360})
		CHECK(BoothFiles::copySize(QString::number(size)) == size);
	CHECK(BoothFiles::copySize("original") == 0 && BoothFiles::copySize("full") == 0);
	CHECK(BoothFiles::copySize("2160") == 0 && BoothFiles::copySize("") == 0);

	// ---- which file answers video.fetch
	const QString made = QDir(d.path()).filePath("made.mp4");
	{
		QFile f(made);
		CHECK(f.open(QIODevice::WriteOnly));
		f.write("video");
	}
	const auto job = [&](const QString &id, int w, int h) {
		QJsonObject j{{"id", id}, {"state", "done"}, {"output", made}, {"clipId", "c"}, {"n", 1}};
		if (w)
			j["video"] = QJsonObject{{"w", w}, {"h", h}};
		return j;
	};
	const auto copies = [] {
		return QDir(BoothFiles::jobs()).entryList({"*.json"}, QDir::Files).size();
	};
	BoothFiles::PhoneVideo p;
	// at or above the video's own shorter side: the video, no copy; portrait counts by its width
	const struct {
		int w, h;
		const char *quality;
	} original[] = {
		{854, 480, "480"},    {854, 480, "720"},    {854, 480, "1440"},       {1920, 1080, "1080"},
		{1080, 1920, "1080"}, {1920, 1080, "full"}, {1920, 1080, "original"}, {0, 0, "full"},
		{640, 360, "360"},    {1920, 1036, "1080"},
	};
	for (const auto &o : original) {
		p = {};
		CHECK(BoothFiles::phoneVideo(job("o", o.w, o.h), o.quality, "Phone", "id", &p).isEmpty());
		CHECK(p.path == made && p.copyId.isEmpty() && !p.added && p.name == "made.mp4");
	}
	CHECK(copies() == 0);
	const struct {
		int w, h;
		const char *quality;
	} smaller[] = {
		{3840, 2160, "1440"}, {1920, 1080, "720"}, {1080, 1920, "720"},
		{854, 480, "360"},    {1920, 1036, "720"}, {0, 0, "1080"}, /* not known: the PC app looks */
	};
	int n = 0;
	for (const auto &o : smaller) {
		const QString id = QString("s%1").arg(n++);
		p = {};
		CHECK(BoothFiles::phoneVideo(job(id, o.w, o.h), o.quality, "Phone", "id", &p).isEmpty());
		CHECK(p.path.isEmpty() && p.added && p.copyId == id + "-" + o.quality);
		const QJsonObject j = BoothFiles::readJson(QDir(BoothFiles::jobs()).filePath(p.copyId + ".json"));
		CHECK(j.value("kind").toString() == "phone" && j.value("height").toInt() == QString(o.quality).toInt());
		p = {};
		CHECK(BoothFiles::phoneVideo(job(id, o.w, o.h), o.quality, "Phone", "id", &p).isEmpty());
		CHECK(!p.added && !p.copyId.isEmpty()); /* asked twice: one job */
	}
	CHECK(copies() == n);
	// the phones are told a copy's size, to say "Copy for a phone, 720p"
	{
		BoothLists look;
		int told = 0;
		for (const QJsonValue &v : look.jobs())
			if (v.toObject().value("kind").toString() == "phone") {
				CHECK(v.toObject().value("height").toInt() >= 360);
				told++;
			}
		CHECK(told == n);
	}
	// the PC app found it needed no copy: the video, and the job isn't made over and over
	BoothFiles::writeJson(QDir(BoothFiles::status()).filePath("s5-1080.json"),
			      QJsonObject{{"state", "done"}, {"original", true}, {"updated", 1000}});
	p = {};
	CHECK(BoothFiles::phoneVideo(job("s5", 0, 0), "1080", "Phone", "id", &p).isEmpty());
	CHECK(p.path == made && copies() == n);
	BoothFiles::prunePhoneCopies(24 * 3600 * 1000); /* and goes after a day */
	CHECK(copies() == n - 1);
	CHECK(BoothFiles::phoneVideo(QJsonObject{{"id", "w"}, {"state", "cutting"}}, "720", "P", "i", &p) ==
	      "not_ready");

	// ---- what a connection may hold before its message is whole
	const qint64 mb1 = 1024 * 1024;
	CHECK(BoothFiles::mayHold(true, BoothFiles::kMaxLine, 0));
	CHECK(!BoothFiles::mayHold(true, BoothFiles::kMaxLine + 1, 0));
	CHECK(BoothFiles::mayHold(false, BoothFiles::kMaxNewLine, 0));
	CHECK(!BoothFiles::mayHold(false, BoothFiles::kMaxNewLine + 1, 0));
	CHECK(!BoothFiles::mayHold(true, 11 * mb1, 22 * mb1));
	CHECK(BoothFiles::mayHold(true, 1000, 100 * mb1)); /* a short one is never refused */

	// ---- whose video is it, when two clips' jobs name one file
	{
		const QString shared = QDir(d.path()).filePath("shared.mp4");
		const auto be = [](quint32 v) {
			QByteArray b(4, '\0');
			for (int i = 0; i < 4; i++)
				b[i] = char(v >> (24 - 8 * i));
			return b;
		};
		const QByteArray mvhd =
			be(108) + "mvhd" + be(0) + be(0) + be(0) + be(1000) + be(4000) + QByteArray(80, '\0');
		const QByteArray mp4 = be(16) + "ftypisom" + be(0) + be(8 + mvhd.size()) + "moov" + mvhd;
		QFile f(shared);
		CHECK(f.open(QIODevice::WriteOnly) && f.write(mp4) == mp4.size());
		f.close();
		CHECK(BoothFiles::mp4Seconds(shared) == 4.0 && BoothFiles::mp4Seconds("/nowhere") == 0);
		const qint64 written = QFileInfo(shared).lastModified().toMSecsSinceEpoch();
		for (const QString &name : QDir(BoothFiles::jobs()).entryList({"*.json"}, QDir::Files))
			QFile::remove(QDir(BoothFiles::jobs()).filePath(name));
		const auto claim = [&](const QString &id, const QJsonObject &with) {
			BoothFiles::writeJson(QDir(BoothFiles::jobs()).filePath(id + ".json"),
					      QJsonObject{{"id", id}, {"file", "r.mkv"}, {"clipId", id}});
			QJsonObject s{{"state", "done"}, {"output", shared}};
			for (auto it = with.begin(); it != with.end(); ++it)
				s[it.key()] = it.value();
			BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(id + ".json"), s);
		};
		// "finished" counts, however late the status was written since
		claim("one", {{"finished", written - 9000}, {"updated", written + 9000}});
		claim("two", {{"finished", written + 5}});
		CHECK(BoothFiles::lostVideos() == QSet<QString>{"one"});
		// both could have written it: the size, or the length, says which
		claim("one", {{"finished", written + 5}, {"length", 2.0}});
		claim("two", {{"finished", written + 5}, {"length", 4.0}});
		CHECK(BoothFiles::lostVideos() == QSet<QString>{"one"});
		claim("one", {{"finished", written + 5}, {"video", QJsonObject{{"bytes", mp4.size()}}}});
		claim("two", {{"finished", written + 5}, {"video", QJsonObject{{"bytes", mp4.size() + 1}}}});
		CHECK(BoothFiles::lostVideos() == QSet<QString>{"two"});
		// nothing tells them apart: neither
		claim("one", {{"finished", written + 5}, {"length", 4.0}});
		claim("two", {{"finished", written + 5}, {"length", 4.0}});
		CHECK(BoothFiles::lostVideos() == (QSet<QString>{"one", "two"}));
		// the file's time was changed, so the times rule everyone out: still its only possible owner
		claim("one", {{"finished", 1000}, {"length", 2.0}});
		claim("two", {{"finished", 1000}, {"length", 4.0}});
		CHECK(BoothFiles::lostVideos() == QSet<QString>{"one"});
		// the apps are told when a video was made: its Videos list goes by that day
		claim("one", {{"finished", 1000}, {"updated", 2000}});
		BoothLists look;
		int told = 0;
		for (const QJsonValue &v : look.jobs())
			if (v.toObject().value("id").toString() == "one") {
				CHECK(v.toObject().value("finished").toInteger() == 1000);
				told++;
			}
		CHECK(told == 1);
	}

	// ---- what went wrong: plain words, also for jobs that failed before there were codes
	for (const char *code : {"piece_damaged", "disk_full", "recording_unreadable", "recording_missing",
				 "wrong_length", "no_sound", "save_failed", "tools_missing", "other"}) {
		const QString words = BoothFiles::plainError(code, 4815000);
		CHECK(!words.isEmpty() && !words.contains('/') && !words.contains('\\'));
	}
	CHECK(BoothFiles::plainError("piece_damaged", 4815000).contains("at 01:20:15 on the PC"));
	const QString raw = "[concat] Impossible to open 'C:/Users/x/cutter/work/1/p0000.mkv'";
	QJsonObject old = BoothFiles::plainStatus(QJsonObject{{"state", "failed"}, {"error", raw}});
	CHECK(old.value("errorCode").toString() == "other" && old.value("detail").toString() == raw);
	CHECK(!old.value("error").toString().contains('/'));
	old = BoothFiles::plainStatus(QJsonObject{{"error", "Recording not found: D:/a.mkv"}});
	CHECK(old.value("errorCode").toString() == "recording_missing");
	CHECK(BoothFiles::plainStatus(old) == old);
	CHECK(BoothFiles::plainStatus(QJsonObject{{"state", "done"}}) == (QJsonObject{{"state", "done"}}));

	// ---- the recording's URL
	const QString win = "C:/Users/Ann & Bo/Videos/10 o'clock #1.mkv";
	CHECK(BoothFiles::fileUrl(win, true) ==
	      "file://localhost/C%3a/Users/Ann%20%26%20Bo/Videos/10%20o%27clock%20%231.mkv");
	CHECK(BoothFiles::fileUrl(win, false) == "file:///C:/Users/Ann%20%26%20Bo/Videos/10%20o%27clock%20%231.mkv");
	CHECK(BoothFiles::fileUrl("D:\\Rec\\é<.mp4", false) == "file:///D:/Rec/%C3%A9%3C.mp4");
	CHECK(BoothFiles::fileUrl("//nas/video/a b.mkv", false) == "file://nas/video/a%20b.mkv");
	CHECK(BoothFiles::fileUrl("/home/a b.mkv", true) == "file://localhost/home/a%20b.mkv");
	CHECK(BoothFiles::fileUrl("/home/a b.mkv", false) == "file:///home/a%20b.mkv");

	// ---- the files beside the recording
	const QString rec = QDir(d.path()).filePath("2026-12-20 10-00-00.mkv");
	const auto read = [&](const char *ext) {
		QFile f(QDir(d.path()).filePath(QString("2026-12-20 10-00-00.") + ext));
		return f.open(QIODevice::ReadOnly) ? f.readAll() : QByteArray("(none)");
	};
	QJsonObject written;
	CHECK(BoothFiles::writeClipFiles(rec,
					 QJsonObject{{"edl", "e {{RECORDING_URL}}"},
						     {"csv", "c"},
						     {"xml", "<pathurl>{{RECORDING_URL}}</pathurl>"},
						     {"fcpxml", "<media-rep src=\"{{RECORDING_URL}}\"/>"}},
					 &written)
		      .isEmpty());
	CHECK(written.size() == 4 && written.value("fcpxml").toString() == "2026-12-20 10-00-00.fcpxml");
	CHECK(read("xml") == "<pathurl>" + BoothFiles::fileUrl(rec, true).toUtf8() + "</pathurl>");
	CHECK(read("fcpxml") == "<media-rep src=\"" + BoothFiles::fileUrl(rec, false).toUtf8() + "\"/>");
	CHECK(read("edl") == "e {{RECORDING_URL}}" && read("csv") == "c");
	// an older phone sends two; replaced, and the others are left
	written = {};
	CHECK(BoothFiles::writeClipFiles(rec, QJsonObject{{"edl", "new"}}, &written).isEmpty());
	CHECK(written.size() == 1 && read("edl") == "new" && read("csv") == "c");
	// too large: nothing of that call is written
	const QString mb(1024 * 1024, 'x');
	written = {};
	CHECK(BoothFiles::writeClipFiles(rec, QJsonObject{{"edl", "no"}, {"xml", mb.repeated(4) + "x"}}, &written) ==
	      "too_large");
	CHECK(written.isEmpty() && read("edl") == "new");
	CHECK(BoothFiles::writeClipFiles(rec, QJsonObject{{"csv", mb + "x"}}, &written) == "too_large");
	CHECK(BoothFiles::writeClipFiles(rec, QJsonObject{{"xml", mb.repeated(4)}, {"fcpxml", mb.repeated(4)}},
					 &written)
		      .isEmpty());
	CHECK(BoothFiles::writeClipFiles("/nowhere/x.mkv", QJsonObject{{"edl", "e"}}, &written) == "write_failed");

	// ---- a recording's picture on its list and its jobs
	const QString file = "2026-12-20 10-00-00.mkv";
	BoothLists b;
	b.load();
	b.resolve = [&](const QString &f) {
		return f == file ? rec : QString();
	};
	CHECK(!b.list(file).contains("video"));
	CHECK(BoothFiles::readJson(QDir(BoothFiles::mediaWanted()).filePath(file + ".json")).value("path") == rec);
	CHECK(b.reloadChanged().isEmpty());
	CHECK(!b.list("other.mkv").contains("video")); /* not a recording it knows: not asked for */
	CHECK(!QFileInfo::exists(QDir(BoothFiles::mediaWanted()).filePath("other.mkv.json")));
	BoothActor booth{"booth-phone-0000001", "Booth", true};
	QJsonObject out;
	CHECK(b.request(file, booth, "p", QJsonObject{{"id", "p"}, {"from", 0}, {"to", 5000}}, &out).isEmpty());
	CHECK(!out.value("job").toObject().contains("video"));
	const QString id = out.value("job").toObject().value("id").toString();
	const QJsonObject found{{"w", 854}, {"h", 480}, {"fps", 25}, {"fpsNum", 25}, {"fpsDen", 1}};
	BoothFiles::writeJson(QDir(BoothFiles::media()).filePath(file + ".json"), QJsonObject{{"video", found}});
	CHECK(b.reloadChanged() == QStringList{file}); /* found: everyone is told, once */
	CHECK(b.reloadChanged().isEmpty());
	CHECK(b.list(file).value("video").toObject() == found);
	const auto view = [&] {
		for (const QJsonValue &j : b.jobs())
			if (j.toObject().value("id").toString() == id)
				return j.toObject().value("video").toObject();
		return QJsonObject();
	};
	CHECK(view() == found);
	QJsonObject whole = found;
	whole["bytes"] = 1234;
	const QString status = QDir(BoothFiles::status()).filePath(id + ".json");
	BoothFiles::writeJson(status, QJsonObject{{"state", "done"}, {"video", whole}});
	CHECK(view() == whole);
	BoothFiles::writeJson(status, QJsonObject{{"state", "waiting"}, {"video", whole}});
	CHECK(view() == found); /* being made again: no size of the old file */
}

/* video.order: the order a phone gives the videos that wait */
static void testOrder()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	BoothLists b;
	b.load();
	b.resolve = [&](const QString &) {
		return QDir(d.path()).filePath(file);
	};
	const BoothActor booth{"booth-phone-0000001", "Booth", true};
	const BoothActor ana{"ana-phone-00000001", "Ana", false};
	QJsonObject out;
	const auto ask = [&](const char *id) {
		CHECK(b.request(file, booth, id, clip(id, 1000, 5000), &out).isEmpty());
		QThread::msleep(3); /* each older than the next */
		return out.value("job").toObject().value("id").toString();
	};
	const QString a = ask("a"), c = ask("c"), e = ask("e"), g = ask("g"), h = ask("h");
	const auto setState = [](const QString &job, const char *state) {
		BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(job + ".json"),
				      QJsonObject{{"state", state}});
	};
	const auto order = [] {
		QStringList ids;
		for (const QJsonValue &v : BoothFiles::readJson(BoothFiles::settingsFile()).value("order").toArray())
			ids << v.toString();
		return ids;
	};
	const auto set = [&](const QStringList &ids) {
		return b.setOrder(booth, QJsonArray::fromStringList(ids), &out);
	};
	const auto bytes = [] {
		QFile f(BoothFiles::settingsFile());
		return f.open(QIODevice::ReadOnly) ? f.readAll() : QByteArray();
	};

	// only the controller, and only a list of ids; nothing is written
	CHECK(b.setOrder(ana, QJsonArray{c, a}, &out) == "not_controller");
	CHECK(set({}) == "bad_order");
	CHECK(b.setOrder(booth, QJsonArray{a, 5}, &out) == "bad_order");
	QStringList many;
	for (int i = 0; i < 501; i++)
		many << QString::number(i);
	CHECK(set(many) == "bad_order");
	CHECK(!QFile::exists(BoothFiles::settingsFile()));

	// no settings file yet: only the order is written, every job in it
	CHECK(set({h, g, e, c, a}).isEmpty());
	CHECK(order() == (QStringList{h, g, e, c, a}));
	CHECK(BoothFiles::readJson(BoothFiles::settingsFile()).keys() == QStringList{"order"});
	{
		QHash<QString, int> place;
		for (const QJsonValue &v : out.value("jobs").toArray())
			place.insert(v.toObject().value("id").toString(), v.toObject().value("order").toInt(-1));
		CHECK(place.size() == 5 && place.value(h, -1) == 0 && place.value(a, -1) == 4);
	}

	// those named swap among their own places: one the sender didn't know stays where it was
	CHECK(set({c, g}).isEmpty());
	CHECK(order() == (QStringList{h, c, e, g, a}));
	const QString fresh = ask("fresh");
	CHECK(set({a, h}).isEmpty());
	CHECK(order() == (QStringList{a, c, e, g, h, fresh}));

	// being made, finished, failed and unknown are not moved and no error; paused is moved
	setState(a, "cutting");
	setState(c, "done");
	setState(e, "failed");
	setState(g, "paused");
	CHECK(set({fresh, "nobody", c, e, a, h, g, fresh}).isEmpty());
	CHECK(order() == (QStringList{a, c, e, fresh, h, g}));
	setState(a, "checking");
	CHECK(set({g, a}).isEmpty() && order() == (QStringList{a, c, e, fresh, h, g}));

	// the PC app's other settings stay
	QJsonObject kept = BoothFiles::readJson(BoothFiles::settingsFile());
	kept["outputDir"] = "E:/Videos";
	kept["pausedAll"] = true;
	kept["moved"] = QJsonObject{{"x", "y"}};
	kept["somethingNewer"] = 7;
	BoothFiles::writeJson(BoothFiles::settingsFile(), kept);
	CHECK(set({g, fresh}).isEmpty());
	kept["order"] = QJsonArray::fromStringList({a, c, e, g, h, fresh});
	CHECK(BoothFiles::readJson(BoothFiles::settingsFile()) == kept);

	// held by the other program: "busy", nothing written
	{
		QLockFile lock(BoothFiles::settingsLock());
		CHECK(lock.tryLock(0));
		const QByteArray before = bytes();
		CHECK(set({fresh, g}) == "busy");
		CHECK(bytes() == before);
	}
	CHECK(set({fresh, g}).isEmpty());

	// a file that is there and can't be read is left as it is
	for (const char *broken : {"{\"outputDir\": \"E:/Vid", ""}) {
		QFile f(BoothFiles::settingsFile());
		CHECK(f.open(QIODevice::WriteOnly | QIODevice::Truncate));
		f.write(broken);
		f.close();
		CHECK(set({g, fresh}) == "write_failed");
		CHECK(bytes() == QByteArray(broken));
	}
}

int main()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QString rec = QDir(d.path()).filePath("2026-12-20 10-00-00.mkv");
	QFile f(rec);
	f.open(QIODevice::WriteOnly);
	f.write("x");
	f.close();
	BoothLists b;
	b.load();
	b.resolve = [&](const QString &file) {
		return file == "2026-12-20 10-00-00.mkv" ? rec : QString();
	};
	const QString file = "2026-12-20 10-00-00.mkv";
	BoothActor booth{"booth-phone-0000001", "Booth", true};
	BoothActor ana{"ana-phone-00000001", "Ana", false};
	QJsonObject out;

	// the controller's clips go on the list with numbers; another device can't sync
	CHECK(b.sync(file, booth, QJsonArray{clip("a", 120000, 240000, "Sermon"), clip("b", 300000, 330000)}, &out)
		      .isEmpty());
	CHECK(find(out, "a").value("n").toInt() == 1);
	CHECK(find(out, "b").value("n").toInt() == 2);
	CHECK(find(out, "a").value("by").toString() == "Booth");
	CHECK(b.sync(file, ana, QJsonArray{}, &out) == "not_controller");
	// all of them deleted on the phone: an empty list takes them off, and files with no marks are written
	{
		const QString gone = "2026-12-13 10-00-00.mkv";
		b.resolve = [&](const QString &) {
			return rec;
		};
		CHECK(b.sync(gone, booth, QJsonArray{clip("z", 1000, 2000)}, &out).isEmpty());
		CHECK(b.sync(gone, booth, QJsonArray{}, &out).isEmpty());
		CHECK(out.value("clips").toArray().isEmpty());
		QJsonObject files;
		CHECK(BoothFiles::writeClipFiles(rec, QJsonObject{{"edl", "TITLE: x\n"}, {"csv", "number\n"}}, &files)
			      .isEmpty());
		CHECK(files.size() == 2);
		b.resolve = [&](const QString &name) {
			return name == "2026-12-20 10-00-00.mkv" ? rec : QString();
		};
	}

	// a suggestion waits, gets a number when accepted
	CHECK(b.suggest(file, ana, clip("s1", 90000, 180000, "Ana's"), &out).isEmpty());
	CHECK(find(out, "s1").value("state").toString() == "suggested");
	CHECK(find(out, "s1").value("n").toInt() == 0);
	CHECK(b.setState(file, ana, "s1", "official", &out) == "not_controller");
	CHECK(b.setState(file, booth, "s1", "official", &out).isEmpty());
	CHECK(find(out, "s1").value("n").toInt() == 3);

	// only its maker may change a clip; the change keeps it official
	CHECK(b.suggest(file, BoothActor{"bob-phone-00000001", "Bob", false}, clip("s1", 0, 5000), &out) ==
	      "not_yours");
	CHECK(b.suggest(file, ana, clip("s1", 95000, 180000, "Ana's"), &out).isEmpty());
	CHECK(find(out, "s1").value("state").toString() == "official");
	CHECK(find(out, "s1").value("from").toInteger() == 95000);

	// join: 1:35 to 4:00, the other hidden; numbers stay
	CHECK(b.join(file, booth, {"a", "s1"}, &out).isEmpty());
	CHECK(find(out, "a").value("from").toInteger() == 95000);
	CHECK(find(out, "a").value("to").toInteger() == 240000);
	CHECK(find(out, "s1").value("state").toString() == "hidden");

	// a sync without a clip takes the controller's own clip off, not Ana's
	CHECK(b.sync(file, booth, QJsonArray{clip("a", 95000, 240000, "Sermon")}, &out).isEmpty());
	CHECK(find(out, "b").isEmpty());
	CHECK(!find(out, "s1").isEmpty());

	// cut-outs are kept inside the clip, merged, and change the signature
	QJsonObject withSkips = clip("c", 10000, 70000);
	withSkips["skips"] = QJsonArray{QJsonArray{20000, 30000}, QJsonArray{25000, 35000}, QJsonArray{0, 5000}};
	CHECK(b.suggest(file, booth, withSkips, &out).isEmpty());
	CHECK(find(out, "c").value("skips").toArray().size() == 1);
	CHECK(find(out, "c").value("skips").toArray().at(0).toArray().at(1).toInteger() == 35000);
	CHECK(BoothLists::signature(find(out, "c")) != BoothLists::signature(clip("c", 10000, 70000)));
	CHECK(b.suggest(file, booth, clip("bad", 5000, 5050), &out) == "bad_times");

	// videos: Ana's request waits for approval; the controller's goes straight to Clip Cutter
	CHECK(b.request(file, ana, "a", {}, &out).isEmpty());
	CHECK(out.value("state").toString() == "waiting_approval");
	const QString rid = out.value("request").toObject().value("rid").toString();
	CHECK(b.request(file, ana, "a", {}, &out).isEmpty()); // asked twice: one request
	CHECK(b.pending().size() == 1);
	CHECK(b.decide(rid, ana, true, &out) == "not_controller");
	CHECK(b.decide(rid, booth, true, &out).isEmpty());
	CHECK(out.value("state").toString() == "queued");
	const QJsonObject job = out.value("job").toObject();
	CHECK(job.value("sources").toArray().at(0).toObject().value("path").toString() == rec);
	CHECK(job.value("date").toString() == "2026-12-20");
	CHECK(QFile::exists(QDir(BoothFiles::jobs()).filePath(job.value("id").toString() + ".json")));
	CHECK(b.pending().isEmpty());

	// a personal clip (not on the list) can be asked for too; approval off lets it through
	b.setApproval(false);
	CHECK(b.request(file, ana, "p1", clip("p1", 1000, 9000), &out).isEmpty());
	CHECK(out.value("state").toString() == "queued");
	CHECK(b.request("nope.mkv", ana, "a", {}, &out) == "unknown_recording");

	// Clip Cutter's word on a job, and "ready" once
	b.newlyDone();
	BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(job.value("id").toString() + ".json"),
			      QJsonObject{{"state", "done"}, {"output", "x.mp4"}});
	CHECK(b.newlyDone().size() == 1);
	CHECK(b.newlyDone().isEmpty());
	CHECK(b.jobs().size() == 2);

	// "edited" is a yes/no for the phones: only a maker's change after the booth accepted the clip
	CHECK(!find(b.list(file), "a").value("edited").toBool());
	CHECK(find(b.list(file), "a").value("changedAt").toDouble() > 0);

	// another program (Clip Cutter's editor) changes the list on disk: the next poll notices
	CHECK(b.reloadChanged().isEmpty());
	{
		BoothLists editor;
		editor.load();
		editor.resolve = b.resolve;
		BoothActor cutter{"clip-cutter", "Clip Cutter", true};
		QJsonObject moved = find(editor.list(file), "a");
		const qint64 newEnd = moved.value("from").toInteger() + 5000;
		moved["to"] = newEnd;
		CHECK(editor.suggest(file, cutter, moved, &out).isEmpty());
	}
	const QStringList changed = b.reloadChanged();
	CHECK(changed.size() == 1 && changed.value(0) == file);
	CHECK(find(b.list(file), "a").value("to").toInteger() ==
	      find(b.list(file), "a").value("from").toInteger() + 5000);
	CHECK(b.reloadChanged().isEmpty());

	// ---- the same video is never queued twice
	b.setApproval(false);
	const auto count = [] {
		return QDir(BoothFiles::jobs()).entryList({"*.json"}, QDir::Files).size();
	};
	const auto setStatus = [](const QString &id, const QJsonObject &o) {
		BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(id + ".json"), o);
	};
	const auto view = [&b](const QString &id) {
		for (const QJsonValue &v : b.jobs())
			if (v.toObject().value("id").toString() == id)
				return v.toObject();
		return QJsonObject();
	};
	CHECK(b.suggest(file, booth, clip("q", 400000, 460000, "Testimony"), &out).isEmpty());
	CHECK(b.request(file, booth, "q", {}, &out).isEmpty());
	const QString first = out.value("job").toObject().value("id").toString();
	CHECK(!out.value("already").toBool());
	CHECK(out.value("job").toObject().value("state").toString() == "waiting");
	const qsizetype one = count();
	for (const char *state : {"waiting", "paused", "cutting", "checking"}) {
		setStatus(first, QJsonObject{{"state", state}});
		CHECK(b.request(file, booth, "q", {}, &out).isEmpty());
		CHECK(out.value("state").toString() == "queued");
		CHECK(out.value("already").toBool());
		CHECK(out.value("job").toObject().value("id").toString() == first);
		CHECK(out.value("job").toObject().value("state").toString() == QString(state));
		CHECK(count() == one);
	}
	// every job is "now" (older phones show the right thing), also one kept from before that says
	// "after", in its status file too
	{
		const QString path = QDir(BoothFiles::jobs()).filePath(first + ".json");
		QJsonObject j = BoothFiles::readJson(path);
		CHECK(j.value("when").toString() == "now");
		j["when"] = "after";
		BoothFiles::writeJson(path, j);
		setStatus(first, QJsonObject{{"state", "waiting"}, {"when", "after"}, {"whenAt", 1}});
		CHECK(view(first).value("when").toString() == "now");
		CHECK(b.request(file, booth, "q", {}, &out).isEmpty());
		CHECK(out.value("already").toBool() && count() == one);
		CHECK(out.value("job").toObject().value("when").toString() == "now");
	}
	// finished, failed and cancelled jobs never block a new one
	for (const char *state : {"done", "failed", "cancelled"}) {
		setStatus(first, QJsonObject{{"state", state}});
		CHECK(b.request(file, booth, "q", {}, &out).isEmpty());
		CHECK(!out.value("already").toBool());
		const QString again = out.value("job").toObject().value("id").toString();
		CHECK(again != first && count() == one + 1);
		QFile::remove(QDir(BoothFiles::jobs()).filePath(again + ".json"));
	}
	setStatus(first, QJsonObject{{"state", "waiting"}});
	// the clip changed and its job hasn't started: the new one takes its place
	CHECK(b.suggest(file, booth, clip("q", 400000, 470000, "Testimony"), &out).isEmpty());
	CHECK(b.request(file, booth, "q", {}, &out).isEmpty());
	const QString second = out.value("job").toObject().value("id").toString();
	CHECK(second != first && !out.value("already").toBool() && count() == one);
	// ... in the list, too: its place in the order the person gave, and its pause
	{
		const auto ask = [&](qint64 to) {
			CHECK(b.suggest(file, booth, clip("r", 500000, to, "Reading"), &out).isEmpty());
			CHECK(b.request(file, booth, "r", {}, &out).isEmpty());
			return out.value("job").toObject().value("id").toString();
		};
		const QString orderFile = QDir(BoothFiles::root()).filePath("cutter/settings.json");
		const QJsonObject kept = BoothFiles::readJson(orderFile);
		const qsizetype had = count();
		const QString old = ask(510000);
		const qint64 created = view(old).value("created").toInteger();
		QJsonObject withOrder = kept;
		withOrder["order"] = QJsonArray{"x1", old, "x2"};
		BoothFiles::writeJson(orderFile, withOrder);
		setStatus(old, QJsonObject{{"state", "paused"}});
		QThread::msleep(5);
		const QString changed = ask(520000);
		CHECK(changed != old && count() == had + 1 && view(old).isEmpty());
		CHECK(view(changed).value("state").toString() == "paused");
		CHECK(out.value("job").toObject().value("state").toString() == "paused");
		CHECK(view(changed).value("order").toInt(-1) == 1);
		CHECK(view(changed).value("created").toInteger() == created);
		CHECK(BoothFiles::readJson(orderFile).value("order").toArray() == (QJsonArray{"x1", changed, "x2"}));
		// and again: still paused, in the same place
		const QString later = ask(530000);
		CHECK(view(later).value("state").toString() == "paused");
		CHECK(view(later).value("order").toInt(-1) == 1 && count() == had + 1);
		// ... and while the other program holds the settings: waited for, so its order isn't undone
		std::unique_ptr<QThread> other;
		std::atomic_bool held{false};
		other.reset(QThread::create([&] {
			QLockFile lock(BoothFiles::settingsLock());
			if (!lock.tryLock(0))
				return;
			held = true;
			QThread::msleep(1200);
			QJsonObject theirs = kept;
			theirs["order"] = QJsonArray{"x2", later, "x1"};
			BoothFiles::writeJson(orderFile, theirs);
		}));
		other->start();
		while (!held && other->isRunning())
			QThread::msleep(5);
		const QString last = ask(540000);
		other->wait();
		CHECK(BoothFiles::readJson(orderFile).value("order").toArray() == (QJsonArray{"x2", last, "x1"}));
		QFile::remove(QDir(BoothFiles::jobs()).filePath(last + ".json"));
		BoothFiles::writeJson(orderFile, kept);
		CHECK(count() == had);
	}
	// the new one is written before the old one goes: a disk that takes no more loses neither
	{
		const qsizetype had = count();
		CHECK(b.suggest(file, booth, clip("s", 600000, 610000, "Song"), &out).isEmpty());
		CHECK(b.request(file, booth, "s", {}, &out).isEmpty());
		const QString old = out.value("job").toObject().value("id").toString();
		CHECK(b.suggest(file, booth, clip("s", 600000, 620000, "Song"), &out).isEmpty());
#ifdef Q_OS_UNIX
		rlimit was{}, none{};
		getrlimit(RLIMIT_FSIZE, &was);
		none = was;
		none.rlim_cur = 0;
		signal(SIGXFSZ, SIG_IGN);
		setrlimit(RLIMIT_FSIZE, &none);
		const QString err = b.request(file, booth, "s", {}, &out);
		setrlimit(RLIMIT_FSIZE, &was);
		CHECK(err == "write_failed");
		CHECK(!view(old).isEmpty() && count() == had + 1);
#endif
		// and between the two writes there are both files: only the new one is a job
		const QDir jobs(BoothFiles::jobs());
		QJsonObject twin = BoothFiles::readJson(jobs.filePath(old + ".json"));
		twin["id"] = "twin";
		twin["replaces"] = old;
		BoothFiles::writeJson(jobs.filePath("twin.json"), twin);
		CHECK(view(old).isEmpty() && !view("twin").isEmpty() && count() == had + 2); /* both files */
		QFile::remove(jobs.filePath("twin.json"));
		QFile::remove(jobs.filePath(old + ".json"));
	}
	// but one being made is finished; the new one is a job of its own
	setStatus(second, QJsonObject{{"state", "cutting"}});
	CHECK(b.suggest(file, booth, clip("q", 400000, 480000, "Testimony"), &out).isEmpty());
	CHECK(b.request(file, booth, "q", {}, &out).isEmpty());
	CHECK(count() == one + 1);
	// missing pieces with other times are different jobs; the same piece is one
	const qsizetype before = count();
	CHECK(b.request(file, booth, "q-p", clip("q-p", 1000, 4000), &out, "piece").isEmpty());
	CHECK(b.request(file, booth, "q-p", clip("q-p", 8000, 9000), &out, "piece").isEmpty());
	CHECK(count() == before + 2);
	CHECK(b.request(file, booth, "q-p", clip("q-p", 8000, 9000), &out, "piece").isEmpty());
	CHECK(out.value("already").toBool() && count() == before + 2);
	// approving a request for what is already queued answers that job
	b.setApproval(true);
	CHECK(b.request(file, ana, "q", {}, &out).isEmpty());
	const QString waits = out.value("request").toObject().value("rid").toString();
	CHECK(b.decide(waits, booth, true, &out).isEmpty());
	CHECK(out.value("already").toBool() && count() == before + 2);
	b.setApproval(false);

	// ---- the order the PC app will take them, and whether it can
	const QString cutterSettings = QDir(d.path()).filePath("cutter/settings.json");
	BoothFiles::writeJson(cutterSettings, QJsonObject{{"order", QJsonArray{second, first}}, {"pausedAll", true}});
	CHECK(view(second).value("order").toInt(-1) == 0);
	CHECK(BoothFiles::cutterState(false).value("paused").toBool());
	CHECK(!BoothFiles::cutterState(true).contains("waitsFor")); /* paused by hand says so itself */
	CHECK(!BoothFiles::cutterState(false).value("running").toBool());
	{
		QDir().mkpath(QFileInfo(BoothFiles::cutterLock()).absolutePath());
		QLockFile lock(BoothFiles::cutterLock());
		CHECK(lock.tryLock(0));
		CHECK(BoothFiles::cutterState(false).value("running").toBool());
	}
	BoothFiles::writeJson(cutterSettings, QJsonObject{{"pauseWhileStreaming", true}});
	CHECK(!BoothFiles::cutterState(false).value("paused").toBool());
	CHECK(!BoothFiles::cutterState(false).contains("waitsFor"));
	CHECK(!BoothFiles::cutterState(true).contains("waitsFor")); /* the PC app isn't running */
	{
		QLockFile app(BoothFiles::cutterLock());
		QDir().mkpath(QFileInfo(BoothFiles::cutterLock()).absolutePath());
		CHECK(app.lock());
		CHECK(BoothFiles::cutterState(true).value("waitsFor").toString() == "stream");
		const QString settings = QDir(BoothFiles::root()).filePath("cutter/settings.json");
		const QJsonObject kept = BoothFiles::readJson(settings);
		BoothFiles::writeJson(settings, QJsonObject{{"pauseWhileStreaming", false}});
		CHECK(!BoothFiles::cutterState(true).contains("waitsFor"));
		BoothFiles::writeJson(settings, kept);
	}
	/* the lock a crashed PC app leaves behind doesn't count as the app running: its process is gone,
	 * or its number is another program's by now. The file is only looked at */
	{
		const QString path = BoothFiles::cutterLock();
		QByteArray mine;
		{
			QLockFile lock(path);
			CHECK(lock.tryLock(0));
			QFile f(path);
			CHECK(f.open(QIODevice::ReadOnly));
			mine = f.readAll();
		}
		QProcess gone;
		gone.start("true", QStringList());
		CHECK(gone.waitForStarted());
		const qint64 dead = gone.processId();
		CHECK(gone.waitForFinished());
		auto left = [&](qsizetype line, const QByteArray &word) {
			QByteArrayList lines = mine.split('\n');
			lines[line] = word;
			const QByteArray written = lines.join('\n');
			QFile f(path);
			CHECK(f.open(QIODevice::WriteOnly | QIODevice::Truncate));
			f.write(written);
			f.close();
			const bool running = BoothFiles::cutterState(false).value("running").toBool();
			CHECK(f.open(QIODevice::ReadOnly) && f.readAll() == written); /* not taken, not broken */
			return running;
		};
		CHECK(!left(0, QByteArray::number(dead)));
		CHECK(!left(1, "another-program"));
		CHECK(left(0, QByteArray::number(QCoreApplication::applicationPid())));
		QFile::remove(path);
	}
	/* a request kept from before every video was made at once */
	{
		BoothFiles::writeJson(
			BoothFiles::requestsFile(),
			QJsonObject{{"approval", true},
				    {"pending", QJsonArray{QJsonObject{{"rid", "r1"}, {"when", "after"}}}}});
		BoothLists again;
		again.load();
		CHECK(again.pending().at(0).toObject().value("when").toString() == "now");
	}
	CHECK(BoothFiles::cutterState(true).value("paused").toBool());
	b.setApproval(false);

	// it all survives a restart
	BoothLists again;
	again.load();
	CHECK(!again.approval());
	CHECK(find(again.list(file), "a").value("n").toInt() == 1);

	testVideoAndClipFiles();
	testOrder();
	testClosedState();

	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
