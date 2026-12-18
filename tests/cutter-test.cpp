/*
OBS Director: tests for Clip Cutter's engine (clip-cutter/cutter-engine.*), with the ffmpeg and
ffprobe on the PATH. Run by CI (.github/workflows/plugin-tests.yaml):

  /usr/lib/qt6/libexec/moc clip-cutter/cutter-engine.hpp -o moc_cutter-engine.cpp
  g++ -std=c++17 -fPIC -Isrc -Iclip-cutter $(pkg-config --cflags Qt6Core) tests/cutter-test.cpp \
      clip-cutter/cutter-engine.cpp moc_cutter-engine.cpp src/booth-lists.cpp $(pkg-config --libs Qt6Core) -o cutter-test
  ./cutter-test
*/
#include "booth-lists.hpp"
#include "cutter-engine.hpp"

#include <QCoreApplication>
#include <QDir>
#include <QElapsedTimer>
#include <QFileInfo>
#include <QJsonDocument>
#include <QProcess>
#include <QTemporaryDir>
#include <cstdio>
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)

static double duration(const QString &file)
{
	QProcess p;
	p.start("ffprobe", {"-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", file});
	p.waitForFinished(30000);
	return p.readAllStandardOutput().trimmed().toDouble();
}

/* runs the event loop until [done] or [ms] pass */
template<typename F> static void waitFor(F done, int ms)
{
	QElapsedTimer t;
	t.start();
	while (!done() && t.elapsed() < ms)
		QCoreApplication::processEvents(QEventLoop::AllEvents, 50);
}

int main(int argc, char **argv)
{
	QCoreApplication app(argc, argv);
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	const QString rec = QDir(d.path()).filePath(file);
	// a 40 s "recording": a test picture and a tone, as OBS would make it (H.264 + AAC in MKV)
	QProcess mk;
	mk.start("ffmpeg", {"-hide_banner", "-loglevel", "error",   "-y",
			    "-f",           "lavfi",     "-i",      "testsrc2=s=320x180:r=30:d=40",
			    "-f",           "lavfi",     "-i",      "sine=f=440:d=40",
			    "-c:v",         "libx264",   "-preset", "ultrafast",
			    "-g",           "60",        "-c:a",    "aac",
			    "-shortest",    rec});
	mk.waitForFinished(120000);
	CHECK(QFileInfo::exists(rec));

	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &f) {
		return f == file ? rec : QString();
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	QJsonObject out, c{{"id", "a"}, {"from", 5000}, {"to", 25000}, {"title", "Sermon: grace"}};
	c["skips"] = QJsonArray{QJsonArray{10000, 12000}};
	CHECK(booth.sync(file, ctl, QJsonArray{c}, &out).isEmpty());

	// "after the service" waits while OBS records
	booth.writeState(true, false);
	CHECK(booth.request(file, ctl, "a", "after", {}, &out).isEmpty());
	const QString id = out.value("job").toObject().value("id").toString();

	CutterSettings s;
	s.outputDir = QDir(d.path()).filePath("videos");
	s.marginSec = 0.5;
	s.useGpu = false;
	s.save();

	{
		CutterEngine e;
		e.pieceSec = 4.0;
		e.tick();
		CHECK(!e.busy());
		CHECK(e.line().contains("service"));

		// the service ends: it starts; stop it after two pieces, as a power cut would
		booth.writeState(false, false);
		e.tick();
		CHECK(e.busy());
		waitFor([&] { return QFileInfo::exists(QDir(d.path()).filePath("cutter/work/" + id + "/p0001.mkv")); },
			60000);
		CHECK(QFileInfo::exists(QDir(d.path()).filePath("cutter/work/" + id + "/p0000.mkv")));
	} // the engine goes away mid-job

	{
		// a new Clip Cutter carries on from the pieces it had
		CutterEngine e;
		e.pieceSec = 4.0;
		QJsonObject ready;
		QObject::connect(&e, &CutterEngine::finished, [&](const QJsonObject &j) { ready = j; });
		e.start();
		waitFor([&] { return !ready.isEmpty(); }, 120000);
		CHECK(!ready.isEmpty());
		const QString video = ready.value("output").toString();
		CHECK(QFileInfo(video).fileName() == "2026-12-20 01 Sermon grace.mp4");
		// 4.5 s to 25.5 s, less the 2 s cut out: 19 s
		const double got = duration(video);
		std::printf("video length %.2f s\n", got);
		CHECK(got > 18.5 && got < 19.5);
		const QJsonObject st = BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
		CHECK(st.value("state").toString() == "done");
		CHECK(!QFileInfo::exists(QDir(d.path()).filePath("cutter/work/" + id)));

		// the same clip cut again keeps the earlier video
		CHECK(booth.request(file, ctl, "a", "now", {}, &out).isEmpty());
		ready = {};
		e.tick();
		waitFor([&] { return !ready.isEmpty(); }, 120000);
		CHECK(QFileInfo::exists(
			QFileInfo(video).absoluteDir().filePath("2026-12-20 01 Sermon grace (earlier 1).mp4")));

		// the plugin hears of it once
		booth.newlyDone();
	}

	{
		// a recording OBS remuxed to .mp4 is still found; a missing one is said so
		CutterEngine e;
		const QString mp4 = QDir(d.path()).filePath("2026-12-20 10-00-00.mp4");
		QFile::copy(rec, mp4);
		CHECK(e.locate(QDir(d.path()).filePath("2026-12-20 10-00-00.mov")) == mp4);
		CHECK(e.locate("/nowhere/x.mkv").isEmpty());
	}

	{
		// Fast copies: whole key frames, so a little longer, never shorter
		CutterSettings f = CutterSettings::load();
		f.exact = false;
		f.save();
		CutterEngine e;
		QJsonObject ready;
		QObject::connect(&e, &CutterEngine::finished, [&](const QJsonObject &j) { ready = j; });
		CHECK(booth.request(file, ctl, "p", "now", QJsonObject{{"id", "p"}, {"from", 30000}, {"to", 36000}},
				    &out)
			      .isEmpty());
		e.start();
		waitFor([&] { return !ready.isEmpty(); }, 120000);
		CHECK(!ready.isEmpty());
		const double got = duration(ready.value("output").toString());
		std::printf("fast video length %.2f s\n", got);
		CHECK(got >= 6.9 && got < 10.0);
	}

	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
