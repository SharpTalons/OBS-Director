/*
OBS Director: tests for the booth list and video requests (src/booth-lists.*), plain Qt. Run by CI
(.github/workflows/plugin-tests.yaml):

  g++ -std=c++17 -fPIC -Isrc $(pkg-config --cflags Qt6Core) tests/booth-test.cpp \
      src/booth-lists.cpp $(pkg-config --libs Qt6Core) -o booth-test && ./booth-test
*/
#include "booth-lists.hpp"
#include <QDir>
#include <QFile>
#include <QTemporaryDir>
#include <cstdio>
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
	CHECK(b.request(file, ana, "a", "after", {}, &out).isEmpty());
	CHECK(out.value("state").toString() == "waiting_approval");
	const QString rid = out.value("request").toObject().value("rid").toString();
	CHECK(b.request(file, ana, "a", "after", {}, &out).isEmpty()); // asked twice: one request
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
	CHECK(b.request(file, ana, "p1", "now", clip("p1", 1000, 9000), &out).isEmpty());
	CHECK(out.value("state").toString() == "queued");
	CHECK(b.request("nope.mkv", ana, "a", "now", {}, &out) == "unknown_recording");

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

	// it all survives a restart
	BoothLists again;
	again.load();
	CHECK(!again.approval());
	CHECK(find(again.list(file), "a").value("n").toInt() == 1);

	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
