#!/usr/bin/env python3
"""Run the shipping worker/loader handoff with adversarial startup ordering."""
from pathlib import Path
import os
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = (root / 'app/src/main/cpp/targets/home/home_layout_hooks.cpp').read_text(encoding='utf8')

def function(signature):
    start = source.index(signature + ' {')
    end = source.index('{', start) + 1
    depth = 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

worker = function('void *worker(void *)')
assert worker.index('await_grid_first_render(') < worker.index('while (g_loader_priming.test_and_set(')
assert worker.index('prime_home_layout_first_render_locked();') < worker.index('push_tweaks(config);')
locate = function('std::optional<Located> locate()')
assert locate.index('prime_home_layout_first_render_locked();') < locate.index('bind_animation_consumer(located)')

fixture = r'''
#include <atomic>
#include <cassert>
#include <iostream>
using HookFunction=int(*)(void*,void*,void**);using UnhookFunction=int(*)(void*);
namespace nhk::home_safe_mode { struct Decision{bool blocked;}; Decision decision(){return {false};} }
std::atomic_bool g_first_render_finished{false};
std::atomic_flag g_loader_priming=ATOMIC_FLAG_INIT;
HookFunction g_hook_function=nullptr;UnhookFunction g_unhook_function=nullptr;
unsigned ticks=0,loader_tick=0,installs=0;
int requested_rows=9,cached_rows=0;
bool image=true,config=true;
void prime_home_layout_first_render_locked(){
    if(!image||!config)return;
    ++installs;g_first_render_finished=true;
}
void prime_home_layout_first_render(HookFunction,UnhookFunction);
int hook(void*,void*,void**){return 0;}
bool wait_layout_pass(long ms){
    assert(ms==100);
    // This is the real deadlock/race boundary: the loader cannot wait on a
    // worker that is waiting for it. The first GridInfo consumes immediately.
    assert(!g_loader_priming.test());
    if(++ticks==loader_tick){
        prime_home_layout_first_render(hook,nullptr);
        cached_rows=g_first_render_finished?requested_rows:6;
    }
    return true;
}
'''
fixture += function('void prime_home_layout_first_render(HookFunction hook,UnhookFunction unhook)')
fixture += '\n' + function('void await_grid_first_render(bool requested)')
fixture += r'''
void reset(){ticks=installs=0;cached_rows=0;g_first_render_finished=false;g_loader_priming.clear();image=config=true;}
int main(){
    for(unsigned at:{1u,2u,20u,60u}){
        reset();loader_tick=at;await_grid_first_render(true);
        assert(ticks==at&&installs==1&&cached_rows==9);
    }
    reset();await_grid_first_render(false);assert(ticks==0&&installs==0);
    reset();g_first_render_finished=true;await_grid_first_render(true);assert(ticks==0);
    reset();loader_tick=0;await_grid_first_render(true);assert(ticks==60&&installs==0);
    // An unavailable config/image is never fabricated as success. Recovery
    // remains possible without a loader thread spinning or waiting for us.
    reset();image=false;loader_tick=2;await_grid_first_render(true);
    assert(ticks==60&&installs==0&&cached_rows==6&&!g_loader_priming.test());
    image=true;prime_home_layout_first_render(hook,nullptr);assert(installs==1);
    reset();config=false;loader_tick=1;await_grid_first_render(true);
    assert(ticks==60&&installs==0&&cached_rows==6);
    std::cout<<"grid startup handoff PASS: first consumer, late loader, disabled/cache miss and bounded recovery\n";
}
'''
with tempfile.TemporaryDirectory(prefix='hc-grid-startup-') as temp:
    path = Path(temp)
    (path / 'test.cpp').write_text(fixture, encoding='utf8')
    binary = path / ('test.exe' if os.name == 'nt' else 'test')
    subprocess.run([os.environ.get('CXX', 'c++'), '-std=c++20', '-UNDEBUG', str(path / 'test.cpp'), '-o', str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
