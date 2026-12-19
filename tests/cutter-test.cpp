/*
OBS Director: tests for Clip Cutter's engine (clip-cutter/cutter-engine.*), with the ffmpeg and
ffprobe on the PATH. Run by CI (.github/workflows/plugin-tests.yaml):

  /usr/lib/qt6/libexec/moc clip-cutter/cutter-engine.hpp -o moc_cutter-engine.cpp
  g++ -std=c++17 -fPIC -Isrc -Iclip-cutter $(pkg-config --cflags Qt6Core) tests/cutter-test.cpp \
      clip-cutter/cutter-engine.cpp moc_cutter-engine.cpp src/booth-lists.cpp $(pkg-config --libs Qt6Core) -o cutter-test
  ./cutter-test
*/
#include "booth-lists.hpp"
#include "clip-model.hpp"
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

/* the editor's sums: cut-outs, snapping to a pause, Tighten, silences, undo, times */
static void testModel()
{
	// 30 s of speech-like sound at 8 kHz: quiet for the first 1.2 s, 10.0-12.5 s and after 28.5 s
	QByteArray pcm;
	for (int i = 0; i < 30 * 8000; i++) {
		const double t = i / 8000.0;
		const bool quiet = t < 1.2 || (t >= 10.0 && t < 12.5) || t >= 28.5;
		const qint16 v = quiet ? qint16((i * 7) % 60 - 30) : qint16(((i / 20) % 2 ? 1 : -1) * 9000);
		pcm.append(reinterpret_cast<const char *>(&v), 2);
	}
	Outline o;
	int carry = 0;
	float carryPeak = 0;
	o.addPcm(pcm.left(12346), 8000, &carry, &carryPeak); // in uneven pieces, as FFmpeg sends it
	o.addPcm(pcm.mid(12346), 8000, &carry, &carryPeak);
	CHECK(o.peaks.size() == 3000);
	CHECK(o.endMs() == 30000);

	// a handle near the pause lands in it; one far from any pause stays put
	const qint64 snapped = o.snap(9900, 300);
	CHECK(snapped >= 10000 && snapped <= 10200);
	CHECK(o.snap(5000, 300) == 5000);

	ClipEdit e;
	e.from = 0;
	e.to = 30000;
	// Tighten trims the quiet start and end, keeping 150 ms of breath
	const ClipEdit tight = o.tighten(e);
	CHECK(tight.from >= 1000 && tight.from <= 1100);
	CHECK(tight.to >= 28500 && tight.to <= 28700);

	// the 2.5 s silence is offered, trimmed 200 ms each side; the edges are left to Tighten
	const auto quiet = o.silences(tight);
	CHECK(quiet.size() == 1);
	CHECK(quiet.value(0).first >= 10150 && quiet.value(0).first <= 10250);
	CHECK(quiet.value(0).second >= 12250 && quiet.value(0).second <= 12350);

	// cut-outs merge, stay inside, can't leave under a second; Bring back removes one
	ClipEdit c = tight;
	CHECK(c.cutOut(quiet[0].first, quiet[0].second));
	CHECK(c.skips.size() == 1);
	CHECK(o.silences(c).isEmpty());
	CHECK(c.cutOut(12000, 13000)); // overlaps: joined
	CHECK(c.skips.size() == 1 && c.skips[0].second == 13000);
	CHECK(!c.cutOut(c.from, c.to)); // nothing would be left
	CHECK(c.kept() == (c.to - c.from) - (13000 - c.skips[0].first));
	CHECK(c.bringBack(12500) && c.skips.isEmpty());
	CHECK(!c.bringBack(12500));

	// to and from the booth list's JSON
	c.cutOut(5000, 6000);
	c.title = "Welcome";
	const QJsonObject j = c.applyTo(QJsonObject{{"id", "x"}, {"by", "Ana"}});
	CHECK(j.value("by").toString() == "Ana" && j.value("title").toString() == "Welcome");
	CHECK(ClipEdit::fromJson(j) == c);

	// undo and redo
	EditHistory h;
	h.reset(e);
	h.push(tight);
	h.push(tight); // the same again: nothing new
	h.push(c);
	CHECK(h.undo() == tight);
	CHECK(h.undo() == e);
	CHECK(!h.canUndo());
	CHECK(h.redo() == tight);
	h.push(e);
	CHECK(!h.canRedo());

	// times
	CHECK(hmsMs(3723456) == "01:02:03.456");
	CHECK(parseHms("01:02:03.456") == 3723456);
	CHECK(parseHms("02:03.5") == 123500);
	CHECK(parseHms("75") == 75000);
	CHECK(parseHms("1:00:00") == 3600000);
	CHECK(parseHms("soon") == -1);
}

int main(int argc, char **argv)
{
	testModel();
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
