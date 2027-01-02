#include "translate_engine.h"

#include <dirent.h>

#include <algorithm>
#include <cstring>
#include <sstream>
#include <stdexcept>

#include "common/logging.h"
#include "translator/parser.h"
#include "translator/response.h"
#include "translator/response_options.h"
#include "translator/service.h"

namespace obsd {

using namespace marian::bergamot;

namespace {
std::vector<std::string> list(const std::string &dir)
{
	DIR *d = opendir(dir.c_str());
	if (!d) {
		throw std::runtime_error("no such folder: " + dir);
	}
	std::vector<std::string> names;
	while (dirent *e = readdir(d)) {
		names.emplace_back(e->d_name);
	}
	closedir(d);
	std::sort(names.begin(), names.end());
	return names;
}

bool starts(const std::string &s, const char *p)
{
	return s.rfind(p, 0) == 0;
}

// a download still packed or not yet whole is not a model
bool unfinished(const std::string &s)
{
	for (const std::string end : {".gz", ".part", ".tmp"}) {
		if (s.size() >= end.size() && s.compare(s.size() - end.size(), end.size(), end) == 0) {
			return true;
		}
	}
	return false;
}

// Words after which a full stop doesn't end the sentence. Our own list: the files that come with the splitter are
// LGPL and are not shipped. Without any list "Read St. John" is cut after "St." and translated as two pieces.
const char kAbbreviations[] =
	"Mr\nMrs\nMs\nDr\nRev\nFr\nSt\nSr\nJr\nPr\nProf\nBr\n"
	"Gen\nEx\nLev\nNum\nDeut\nPs\nProv\nIsa\nMatt\nRom\nCor\nGal\nEph\nPhil\nCol\nThess\nTim\nHeb\n"
	"v\nvv\nch\nvs\ncf\ne.g\ni.e\na.m\np.m\nNo #NUMERIC_ONLY#\n";

std::shared_ptr<TranslationModel> load(const std::string &dir)
{
	std::string model, lex, vocab, srcVocab, trgVocab;
	for (const std::string &n : list(dir)) {
		if (unfinished(n)) {
			continue;
		}
		std::string path = dir + "/" + n;
		if (starts(n, "model.")) {
			model = path;
		} else if (starts(n, "lex.")) {
			lex = path;
		} else if (starts(n, "vocab.")) {
			vocab = path;
		} else if (starts(n, "srcvocab.")) {
			srcVocab = path;
		} else if (starts(n, "trgvocab.")) {
			trgVocab = path;
		}
	}
	if (!vocab.empty()) {
		srcVocab = trgVocab = vocab;
	}
	if (model.empty() || lex.empty() || srcVocab.empty() || trgVocab.empty()) {
		throw std::runtime_error("model files missing in " + dir);
	}

	std::ostringstream y;
	y << "models: [\"" << model << "\"]\n"
	  << "vocabs: [\"" << srcVocab << "\", \"" << trgVocab << "\"]\n"
	  << "shortlist: [\"" << lex << "\", false]\n"
	  << "beam-size: 1\n"
	     "normalize: 1.0\n"
	     "word-penalty: 0\n"
	     "max-length-break: 128\n"
	     "mini-batch-words: 1024\n"
	     "workspace: 128\n"
	     "max-length-factor: 2.0\n"
	     "skip-cost: true\n"
	     "check-bytearray: true\n"
	     "cpu-threads: 0\n"
	     "quiet: true\n"
	     "quiet-translation: true\n"
	     "gemm-precision: int8shiftAlphaAll\n"
	     "alignment: soft\n";
	auto options = parseOptionsFromString(y.str(), /*validate=*/false);
	MemoryBundle memory = getMemoryBundleFromConfig(options);
	memory.ssplitPrefixFile = AlignedMemory(sizeof(kAbbreviations) - 1, 64);
	std::memcpy(memory.ssplitPrefixFile.begin(), kAbbreviations, sizeof(kAbbreviations) - 1);
	return std::make_shared<TranslationModel>(options, std::move(memory));
}

// marian calls abort() on any error unless told to throw: without this a bad file kills the app
struct Throwing {
	Throwing() { marian::setThrowExceptionOnAbort(true); }
};
} // namespace

struct Engine::Impl {
	Throwing throwing;
	BlockingService::Config config;
	BlockingService service{config};
	std::shared_ptr<TranslationModel> first, second;
};

Engine::Engine(const std::string &first, const std::string &second) : impl_(std::make_unique<Impl>())
{
	impl_->first = load(first);
	if (!second.empty()) {
		impl_->second = load(second);
	}
}

Engine::~Engine() = default;

Translation Engine::translate(const std::string &text)
{
	std::vector<std::string> in{text};
	std::vector<ResponseOptions> options(1);
	options[0].alignment = true;
	std::vector<Response> responses =
		impl_->second ? impl_->service.pivotMultiple(impl_->first, impl_->second, std::move(in), options)
			      : impl_->service.translateMultiple(impl_->first, std::move(in), options);
	const Response &r = responses.at(0);
	Translation out;
	out.text = r.target.text;
	for (size_t s = 0; s < r.alignments.size() && s < r.size(); s++) {
		const auto &p = r.alignments[s]; // p[target token][source token]
		for (size_t t = 0; t < p.size() && t < r.target.numWords(s); t++) {
			ByteRange target = r.target.wordAsByteRange(s, t);
			size_t best = 0, n = std::min(p[t].size(), r.source.numWords(s));
			for (size_t i = 1; i < n; i++) {
				if (p[t][i] > p[t][best]) {
					best = i;
				}
			}
			ByteRange source = n ? r.source.wordAsByteRange(s, best) : ByteRange{0, 0};
			// (the end-of-sentence token has no letters)
			if (target.size() && source.size()) {
				out.align.emplace_back(target.begin, source.begin);
			}
		}
	}
	return out;
}

} // namespace obsd
