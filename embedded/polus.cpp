#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <objbase.h>
#include <WebView2.h>
#include <jni.h>
#include <atomic>
#include <mutex>
#include <thread>
#include <string>
#include <vector>
#include <functional>
#include <deque>
using namespace std;

// The STA owns WebView2 for the entire game session. No Java calls on its thread.
template<class T,class... A> struct Handler final:T {
    atomic<ULONG> refs{1}; GUID id{}; function<HRESULT(A...)> fn;
    Handler(const wchar_t* iid,function<HRESULT(A...)> f):fn(move(f)){CLSIDFromString(iid,&id);}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID k,void** out) override {
        if(!out)return E_POINTER;
        if(k!=IID_IUnknown&&k!=id){*out=nullptr;return E_NOINTERFACE;}
        *out=static_cast<T*>(this);AddRef();return S_OK;
    }
    ULONG STDMETHODCALLTYPE AddRef() override {return ++refs;}
    ULONG STDMETHODCALLTYPE Release() override {auto n=--refs;if(!n)delete this;return n;}
    HRESULT STDMETHODCALLTYPE Invoke(A... a) override {return fn(a...);}
};
static atomic<int> status{0},fps{0};
static atomic<DWORD> sta{0};
static mutex lockFrame,lockQueue;
static vector<unsigned char> lastFrame;
static deque<pair<wstring,wstring>> commands;
static wstring root,initial;
static ICoreWebView2* web=nullptr;
static ICoreWebView2Controller* ctrl=nullptr;
static bool busy=false;
static void capture(){
    if(!web||busy||status!=2)return;
    IStream* stream=nullptr;
    if(FAILED(CreateStreamOnHGlobal(nullptr,TRUE,&stream)))return;
    busy=true;
    auto cb=new Handler<ICoreWebView2CapturePreviewCompletedHandler,HRESULT>(
        L"{697e05e9-3d8f-45fa-96f4-8ffe1ededaf5}",[stream](HRESULT hr){
            STATSTG stat{};
            if(SUCCEEDED(hr)&&SUCCEEDED(stream->Stat(&stat,STATFLAG_NONAME))&&stat.cbSize.QuadPart<8388608){
                vector<unsigned char> data(stat.cbSize.LowPart);
                ULONG n=0;
                stream->Seek({},STREAM_SEEK_SET,nullptr);
                if(SUCCEEDED(stream->Read(data.data(),data.size(),&n))&&n==data.size()){
                    lock_guard<mutex> g(lockFrame);lastFrame.swap(data);
                }
            }
            stream->Release();busy=false;
            return S_OK;
        });
    if(FAILED(web->CapturePreview(COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_PNG,stream,cb))){
        stream->Release();busy=false;
    }
    cb->Release();
}
static HRESULT setup(HRESULT hr,ICoreWebView2Controller* c){
    if(FAILED(hr)||!c){status=-3;return S_OK;}
    ctrl=c;ctrl->AddRef();
    ctrl->get_CoreWebView2(&web);
    GUID iid{};
    CLSIDFromString(L"{f9614724-5d2b-41dc-aef7-73d62b51543b}",&iid);
    ICoreWebView2Controller3* dpi=nullptr;
    if(SUCCEEDED(ctrl->QueryInterface(iid,(void**)&dpi))){
        dpi->put_ShouldDetectMonitorScaleChanges(FALSE);dpi->put_RasterizationScale(1.0);dpi->Release();
    }
    ctrl->put_Bounds({0,0,800,600});
    ctrl->put_IsVisible(TRUE);
    CLSIDFromString(L"{a0d6df20-3b92-416d-aa0c-437a9c727857}",&iid);
    ICoreWebView2_3* v=nullptr;
    if(FAILED(web->QueryInterface(iid,(void**)&v))){status=-4;return S_OK;}
    v->SetVirtualHostNameToFolderMapping(L"polus.example",(root+L"\\app").c_str(),COREWEBVIEW2_HOST_RESOURCE_ACCESS_KIND_DENY_CORS);
    v->Release();
    ICoreWebView2Settings* settings=nullptr;web->get_Settings(&settings);
    settings->put_AreDefaultContextMenusEnabled(FALSE);settings->put_AreDevToolsEnabled(FALSE);
    settings->put_IsStatusBarEnabled(FALSE);settings->Release();
    EventRegistrationToken token{};
    auto nav=new Handler<ICoreWebView2NavigationStartingEventHandler,ICoreWebView2*,ICoreWebView2NavigationStartingEventArgs*>(
        L"{9adbe429-f36d-432b-9ddc-f8881fbd76e3}",[](auto*,auto* event){
            LPWSTR url=nullptr;event->get_Uri(&url);
            if(!url||wstring(url).find(L"https://polus.example/index.html?")!=0)event->put_Cancel(TRUE);
            else status=1;
            CoTaskMemFree(url);return S_OK;
        });
    web->add_NavigationStarting(nav,&token);nav->Release();
    auto done=new Handler<ICoreWebView2NavigationCompletedEventHandler,ICoreWebView2*,ICoreWebView2NavigationCompletedEventArgs*>(
        L"{d33a35bf-1c49-4f98-93ab-006e0533fe1c}",[](auto*,auto* event){
            BOOL ok=FALSE;event->get_IsSuccess(&ok);status=ok?2:-5;
            if(ok)web->CallDevToolsProtocolMethod(L"Emulation.setFocusEmulationEnabled",L"{\"enabled\":true}",nullptr);
            return S_OK;
        });
    web->add_NavigationCompleted(done,&token);done->Release();
    web->Navigate(initial.c_str());
    return S_OK;
}
static void run(){
    CoInitializeEx(nullptr,COINIT_APARTMENTTHREADED);
    HWND owner=CreateWindowExW(WS_EX_TOOLWINDOW|WS_EX_NOACTIVATE,L"STATIC",L"",WS_POPUP,0,0,800,600,nullptr,nullptr,GetModuleHandleW(nullptr),nullptr);
    auto lib=LoadLibraryW((root+L"\\WebView2Loader.dll").c_str());
    auto create=(decltype(&CreateCoreWebView2EnvironmentWithOptions))GetProcAddress(lib,"CreateCoreWebView2EnvironmentWithOptions");
    if(!owner||!create){status=-1;return;}
    sta=GetCurrentThreadId();
    auto ready=new Handler<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler,HRESULT,ICoreWebView2Environment*>(
        L"{4e8a3389-c9d8-4bd2-b6b5-124fee6cc14d}",[owner](HRESULT hr,auto* env){
            if(FAILED(hr)||!env){status=-2;return S_OK;}
            auto cb=new Handler<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler,HRESULT,ICoreWebView2Controller*>(
                L"{6c4819f3-c9b7-4260-8127-c9f5bde7f68c}",setup);
            if(FAILED(env->CreateCoreWebView2Controller(owner,cb)))status=-3;
            cb->Release();return S_OK;
        });
    if(FAILED(create(nullptr,(root+L"\\profile").c_str(),nullptr,ready)))status=-2;
    ready->Release();
    UINT_PTR timer=SetTimer(nullptr,0,16,nullptr);
    ULONGLONG next=0;
    MSG m{};
    while(GetMessageW(&m,nullptr,0,0)>0){
        if(!m.hwnd&&m.message==WM_TIMER&&m.wParam==timer){
            if(web&&status==2){
                deque<pair<wstring,wstring>> q;
                {lock_guard<mutex> g(lockQueue);
                    if(!commands.empty() && commands.front().first==L"navigate"){
                        q.push_back(std::move(commands.front()));commands.pop_front();
                    }else q.swap(commands);
                }
                for(auto& [name,json]:q){
                    if(name.empty())web->ExecuteScript(json.c_str(),nullptr);
                    else if(name==L"navigate"){status=1;web->Navigate(json.c_str());}
                    else web->CallDevToolsProtocolMethod(name.c_str(),json.c_str(),nullptr);
                }
                int rate=fps.load();auto now=GetTickCount64();
                if(status==2&&rate>0&&now>=next&&!busy){capture();next=now+1000/rate;}
            }
        }else{TranslateMessage(&m);DispatchMessageW(&m);}
    }
    KillTimer(nullptr,timer);
    if(ctrl){ctrl->Close();ctrl->Release();}
    if(web)web->Release();
    DestroyWindow(owner);CoUninitialize();
}
static wstring str(JNIEnv* env,jstring s){
    auto p=env->GetStringChars(s,nullptr);wstring r((const wchar_t*)p,env->GetStringLength(s));
    env->ReleaseStringChars(s,p);return r;
}
extern "C" JNIEXPORT void JNICALL Java_bdengine_Polus_start(JNIEnv* e,jclass,jstring path,jstring url){
    if(status==0){root=str(e,path);initial=str(e,url);status=1;thread(run).detach();}
    else{lock_guard<mutex> g(lockQueue);commands.clear();commands.emplace_back(L"navigate",str(e,url));}
}
extern "C" JNIEXPORT void JNICALL Java_bdengine_Polus_send(JNIEnv* e,jclass,jstring method,jstring data){
    lock_guard<mutex> g(lockQueue);
    if(commands.size()<1024)commands.emplace_back(str(e,method),str(e,data));
}
extern "C" JNIEXPORT int JNICALL Java_bdengine_Polus_frame(JNIEnv* e,jclass,jobject target,jint rate){
    fps=rate;
    if(status<0)return status;
    lock_guard<mutex> g(lockFrame);
    int size=(int)lastFrame.size();
    if(size>0&&size<=e->GetDirectBufferCapacity(target))memcpy(e->GetDirectBufferAddress(target),lastFrame.data(),size);
    else size=0;
    lastFrame.clear();return size;
}
extern "C" JNIEXPORT void JNICALL Java_bdengine_Polus_stop(JNIEnv*,jclass){
    if(sta)PostThreadMessageW(sta,WM_QUIT,0,0);
}
