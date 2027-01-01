#include <jni.h>
#include <llama.h>
#include "metadata_text.h"
#include "model_input.h"
#include "generation_timing.h"
#include "prompt_cache.h"
#include "reply_sampler.h"
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <memory>
#include <mutex>
#include <random>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace {
using Err = std::runtime_error;
std::once_flag init;
std::atomic<bool> cancelled{false};
std::unique_ptr<llama_model, decltype(&llama_model_free)> model(nullptr, llama_model_free);
std::unique_ptr<llama_context, decltype(&llama_free)> ctx(nullptr, llama_free);
// The tokens the context has read, in order. Empty whenever that is not certain.
std::vector<llama_token> held;
std::atomic<int> lastReused{0};
constexpr int maxText = orbit::maxText;
void need(bool ok, const char *code) { if (!ok) throw Err(code); }
void check() { need(!cancelled.load(), "cancelled"); }
std::string read(JNIEnv *e, jbyteArray a) {
    need(a != nullptr, "invalid"); auto n=e->GetArrayLength(a);
    need(n <= maxText, "too_large"); std::string s(n, '\0');
    if(n) e->GetByteArrayRegion(a,0,n,reinterpret_cast<jbyte*>(s.data()));
    need(s.find('\0')==std::string::npos, "invalid"); return s;
}
jbyteArray bytes(JNIEnv *e, const std::string &s) {
    need(s.size()<=maxText, "too_large"); auto a=e->NewByteArray(static_cast<jsize>(s.size()));
    need(a!=nullptr,"memory"); if(!s.empty()) e->SetByteArrayRegion(a,0,s.size(),reinterpret_cast<const jbyte*>(s.data())); return a;
}
std::vector<llama_token> tokenize(const std::string &s) {
    need(model!=nullptr,"not_loaded"); auto *v=llama_model_get_vocab(model.get());
    int n=llama_tokenize(v,s.data(),s.size(),nullptr,0,true,true);
    need(n<0 && n>=-(maxText+16),"invalid_prompt"); std::vector<llama_token> t(-n);
    int actual=llama_tokenize(v,s.data(),s.size(),t.data(),t.size(),true,true);
    need(actual>0 && actual<=static_cast<int>(t.size()),"invalid_prompt"); t.resize(actual); return t;
}
void fail(JNIEnv *e, const char *code) {
    if(!e->ExceptionCheck()) e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),code);
}
void decode(llama_token *tokens,int n) {
    check();
    if(llama_decode(ctx.get(),llama_batch_get_one(tokens,n))!=0) {
        check(); throw Err("decode_failed");
    }
}
#define JNI_FN(method) Java_com_orbit_engine_NativeEngine_##method
#define TRAP(ret) catch(const std::bad_alloc&) {fail(e,"memory");return ret;} catch(const std::exception &x){fail(e,x.what());return ret;} catch(...){fail(e,"engine_error");return ret;}
}
extern "C" JNIEXPORT void JNICALL JNI_FN(resetCancel)(JNIEnv*,jclass){cancelled=false;}
extern "C" JNIEXPORT void JNICALL JNI_FN(cancel)(JNIEnv*,jclass){cancelled=true;}
extern "C" JNIEXPORT void JNICALL JNI_FN(unload)(JNIEnv*,jclass){held.clear();ctx.reset();model.reset();}
extern "C" JNIEXPORT void JNICALL JNI_FN(load)(JNIEnv* e,jclass,jint descriptor,jint context) {
    try {
        need(context>=64 && context<=4096,"invalid_context"); auto file=orbit::modelInput(descriptor);
        std::call_once(init,[]{
            // Do not log model paths, metadata or prompt details to a device-wide diagnostic sink.
            llama_log_set([](ggml_log_level,const char*,void*){},nullptr);
            ggml_log_set([](ggml_log_level,const char*,void*){},nullptr);
            llama_backend_init();
        });held.clear();ctx.reset();model.reset();check();
        auto mp=llama_model_default_params();mp.n_gpu_layers=0;
        mp.progress_callback=[](float,void*){return !cancelled.load();};
        model.reset(llama_model_load_from_file_ptr(file.get(),mp));check();need(model!=nullptr,"load_failed");
        auto cp=llama_context_default_params();cp.n_ctx=context;cp.n_batch=128;cp.n_ubatch=128;
        cp.n_threads=cp.n_threads_batch=orbit::engineThreads(std::thread::hardware_concurrency());cp.abort_callback=[](void*){return cancelled.load();};
        ctx.reset(llama_init_from_model(model.get(),cp));if(!ctx){model.reset();throw Err("load_failed");}
    } TRAP()
}
extern "C" JNIEXPORT jint JNICALL JNI_FN(count)(JNIEnv* e,jclass,jbyteArray p){
    try{return tokenize(read(e,p)).size();}TRAP(0)
}
extern "C" JNIEXPORT jbyteArray JNICALL JNI_FN(metadata)(JNIEnv* e,jclass,jboolean tmpl){
    try{need(model!=nullptr,"not_loaded");if(tmpl){const char *s=llama_model_chat_template(model.get(),nullptr);return bytes(e,orbit::metadataText(s));}
        char s[512]={};
        if(llama_model_meta_val_str(model.get(),"general.name",s,sizeof(s))<0)llama_model_desc(model.get(),s,sizeof(s));
        return bytes(e,s);
    }TRAP(nullptr)
}
extern "C" JNIEXPORT jbyteArray JNICALL JNI_FN(render)(JNIEnv* e,jclass,jobjectArray roles,jobjectArray contents,jbyteArray fallback){
    try{need(model!=nullptr,"not_loaded");int n=e->GetArrayLength(roles);need(n>0 && n<=1024 && n==e->GetArrayLength(contents),"invalid");
        std::vector<std::string> r(n),c(n);std::vector<llama_chat_message> msg(n);
        for(int i=0;i<n;i++){auto a=(jbyteArray)e->GetObjectArrayElement(roles,i);auto b=(jbyteArray)e->GetObjectArrayElement(contents,i);
            r[i]=read(e,a);c[i]=read(e,b);e->DeleteLocalRef(a);e->DeleteLocalRef(b);msg[i]={r[i].c_str(),c[i].c_str()};}
        std::string f=read(e,fallback);
        if(f.empty())f=orbit::metadataText(llama_model_chat_template(model.get(),nullptr));
        need(!f.empty(),"unsupported_template");std::vector<char> out(maxText+1);
        int size=llama_chat_apply_template(f.c_str(),msg.data(),msg.size(),true,out.data(),out.size());
        need(size>=0,"unsupported_template");need(size<=maxText,"too_large");return bytes(e,std::string(out.data(),size));
    }TRAP(nullptr)
}
extern "C" JNIEXPORT jlong JNICALL JNI_FN(generate)(JNIEnv* e,jclass,jbyteArray prompt,jint limit,jobject sink){
    try{need(ctx!=nullptr,"not_loaded");need(limit>0 && limit<=4096,"invalid");
        auto t=tokenize(read(e,prompt));int space=static_cast<int>(llama_n_ctx(ctx.get()))-static_cast<int>(t.size());need(space>0,"context_full");
        // The next question repeats the chat so far, which the context has mostly read already.
        auto *memory=llama_get_memory(ctx.get());size_t reused=orbit::heldStart(held,t);
        // A reply that fails or is stopped leaves this empty, so the one after it starts over.
        held.clear();
        // Some models can't forget only the end of what they read.
        if(reused==0 || !llama_memory_seq_rm(memory,0,reused,-1)){llama_memory_clear(memory,true);reused=0;}
        lastReused=static_cast<int>(reused);
        for(size_t i=reused;i<t.size();i+=128) decode(t.data()+i,std::min<size_t>(128,t.size()-i));
        auto sampler=orbit::replySampler(llama_vocab_n_tokens(llama_model_get_vocab(model.get())),std::random_device{}());
        auto cls=e->GetObjectClass(sink);auto emit=e->GetMethodID(cls,"chunk","([B)V");need(emit!=nullptr,"invalid");
        const auto *v=llama_model_get_vocab(model.get());
        // Finish any queued prompt computation before starting the output interval.
        llama_synchronize(ctx.get());
        check();
        // The timer arms only at the first nonempty output piece, and includes terminal decode.
        orbit::GenerationTiming<> timing;
        for(int i=0;i<std::min<int>(limit,space);i++){
            check();auto token=llama_sampler_sample(sampler.get(),ctx.get(),-1);if(llama_vocab_is_eog(v,token))break;
            char small[256];int n=llama_token_to_piece(v,token,small,sizeof(small),0,false);
            std::string piece;if(n<0){need(n>=-maxText,"too_large");piece.resize(-n);
                n=llama_token_to_piece(v,token,piece.data(),piece.size(),0,false);need(n>=0,"decode_failed");piece.resize(n);
            }else{piece.assign(small,n);}
            if(!piece.empty()){
                timing.beforeChunk();
                auto a=bytes(e,piece);e->CallVoidMethod(sink,emit,a);e->DeleteLocalRef(a);
                if(e->ExceptionCheck())return 0;
                timing.afterChunk();
            }
            if(i+1<std::min<int>(limit,space)){decode(&token,1);t.push_back(token);}
        }
        held=std::move(t);
        return timing.finishNanos();
    }TRAP(0)
}
extern "C" JNIEXPORT jlongArray JNICALL JNI_FN(bench)(JNIEnv* e,jclass){
    try{need(ctx!=nullptr,"not_loaded");auto t=tokenize("Hello");auto token=t.back();
        held.clear();using Clock=std::chrono::steady_clock;auto start=Clock::now();int n=0;
        do {if(n%std::max(1u,llama_n_ctx(ctx.get())-1)==0)llama_memory_clear(llama_get_memory(ctx.get()),true);
            decode(&token,1);llama_synchronize(ctx.get());++n;
        }while(Clock::now()-start<std::chrono::seconds(10));
        jlong sample[2]={n,std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now()-start).count()};
        auto result=e->NewLongArray(2);need(result!=nullptr,"memory");e->SetLongArrayRegion(result,0,2,sample);return result;
    }TRAP(nullptr)
}
// The two below are only read by the device tests.
extern "C" JNIEXPORT jbyteArray JNICALL JNI_FN(samplers)(JNIEnv* e,jclass){
    try{return bytes(e,orbit::describe(orbit::replySampler(4,1).get()));}TRAP(nullptr)
}
extern "C" JNIEXPORT jint JNICALL JNI_FN(reused)(JNIEnv*,jclass){return lastReused;}
