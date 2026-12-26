#import "StockfishBridge.h"

#include <condition_variable>
#include <deque>
#include <iostream>
#include <mutex>
#include <streambuf>
#include <string>
#include <pthread.h>

// main() of Stockfish's main.cpp is compiled as stockfish_main (-Dmain=stockfish_main).
extern int stockfish_main(int argc, char *argv[]);

namespace {

template <typename T> class BlockingQueue {
  public:
    void push(T v) {
        { std::lock_guard<std::mutex> l(m_); q_.push_back(std::move(v)); }
        cv_.notify_one();
    }
    // Waits for an item; returns false once closed and drained.
    bool pop(T &out) {
        std::unique_lock<std::mutex> l(m_);
        cv_.wait(l, [&] { return !q_.empty() || closed_; });
        if (q_.empty()) return false;
        out = std::move(q_.front());
        q_.pop_front();
        return true;
    }
    void close() {
        { std::lock_guard<std::mutex> l(m_); closed_ = true; }
        cv_.notify_all();
    }
  private:
    std::mutex m_;
    std::condition_variable cv_;
    std::deque<T> q_;
    bool closed_ = false;
};

BlockingQueue<std::string> gToEngine;
BlockingQueue<std::string> gFromEngine;

// std::cin replacement: hands the engine one queued command line at a time.
class InBuf : public std::streambuf {
  protected:
    int_type underflow() override {
        std::string line;
        if (!gToEngine.pop(line)) return traits_type::eof();
        buf_ = line + "\n";
        setg(&buf_[0], &buf_[0], &buf_[0] + buf_.size());
        return traits_type::to_int_type(buf_[0]);
    }
  private:
    std::string buf_;
};

// std::cout replacement: splits the engine output into lines.
class OutBuf : public std::streambuf {
  protected:
    int_type overflow(int_type c) override {
        if (c != traits_type::eof()) put(static_cast<char>(c));
        return c;
    }
    std::streamsize xsputn(const char *s, std::streamsize n) override {
        for (std::streamsize i = 0; i < n; ++i) put(s[i]);
        return n;
    }
  private:
    void put(char c) {
        if (c == '\n') { gFromEngine.push(line_); line_.clear(); }
        else if (c != '\r') line_.push_back(c);
    }
    std::string line_;
};

InBuf  gIn;
OutBuf gOut;

void *engineThread(void *) {
    std::cin.rdbuf(&gIn);
    std::cout.rdbuf(&gOut);
    char arg0[] = "stockfish";
    char *argv[] = {arg0, nullptr};
    stockfish_main(1, argv);
    gFromEngine.close();
    return nullptr;
}

}  // namespace

@implementation StockfishBridge

+ (void)start {
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        pthread_attr_t attr;
        pthread_attr_init(&attr);
        pthread_attr_setstacksize(&attr, 16 * 1024 * 1024);
        pthread_t t;
        pthread_create(&t, &attr, engineThread, nullptr);
        pthread_attr_destroy(&attr);
    });
}

+ (void)send:(NSString *)line {
    gToEngine.push(std::string([line UTF8String]));
}

+ (NSString *)readLine {
    std::string s;
    if (!gFromEngine.pop(s)) return nil;
    return [NSString stringWithUTF8String:s.c_str()];
}

@end
