using System;
using System.Threading;
using System.Runtime.InteropServices;
using System.Collections.Generic;
using System.IO;

namespace FishMic {
    // 48 kHz signed 16-bit little-endian. L = mic, R = optional second source.
    internal static class StreamFormat {
        public const int Rate=48000, Samples=480, FrameBytes=Samples*4;
    }

    internal sealed class Mixer {
        public volatile int VoiceGain=100, AiGain=100;
        public volatile bool Paused;
        int voicePeak,aiPeak;
        static void Raise(ref int position,int candidate) {
            for(;;) {
                int previous=Volatile.Read(ref position);
                if(previous>=candidate||Interlocked.CompareExchange(ref position,candidate,previous)==previous)return;
            }
        }
        public int VoicePeak(){return Interlocked.Exchange(ref voicePeak,0);}
        public int AiPeak(){return Interlocked.Exchange(ref aiPeak,0);}
        // Unity gain for a solo speaker, smooth compression above ~ -2dBFS for overlaps.
        static int Limit(int sample) {
            int amplitude=Math.Abs(sample);
            if(amplitude<=26000)return sample;
            int over=amplitude-26000;
            int limited=26000+(int)(over*6700L/(6700+over));
            return sample<0?-limited:limited;
        }
        public void Process(byte[] source,byte[] output) {
            int voice=0,ai=0, vg=VoiceGain, ag=AiGain;
            bool muted=Paused;
            for(int i=0;i<source.Length;i+=4){
                int left=(short)(source[i]|(source[i+1]<<8)),right=(short)(source[i+2]|(source[i+3]<<8));
                voice=Math.Max(voice,Math.Abs(left));
                ai=Math.Max(ai,Math.Abs(right));
                int sample=muted?0:Limit((left*vg+right*ag)/100);
                output[i]=output[i+2]=(byte)sample;
                output[i+1]=output[i+3]=(byte)(sample>>8);
            }
            Raise(ref voicePeak,voice);Raise(ref aiPeak,ai);
        }
    }

    internal sealed class WaveOutput : IDisposable {
        [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)]
        struct WaveCaps {
            public ushort Mid,Pid; public uint DriverVersion;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst=32)] public string? Name;
            public uint Formats; public ushort Channels,Reserved; public uint Support;
        }
        [StructLayout(LayoutKind.Sequential,Pack=2)]
        struct WaveFormat {
            public ushort FormatTag,Channels;
            public uint SamplesPerSec,BytesPerSec;
            public ushort BlockAlign,BitsPerSample,Extra;
        }
        [StructLayout(LayoutKind.Sequential)]
        struct WaveHeader {
            public IntPtr Data; public uint Length,Recorded; public UIntPtr User; public uint Flags,Loops;
            public IntPtr Next; public UIntPtr Reserved;
        }
        static readonly uint HeaderSize=(uint)Marshal.SizeOf(typeof(WaveHeader));
        static readonly int FlagOffset=(int)Marshal.OffsetOf(typeof(WaveHeader),"Flags");
        [DllImport("winmm.dll")] static extern uint waveOutGetNumDevs();
        [DllImport("winmm.dll",EntryPoint="waveOutGetDevCapsW",ExactSpelling=true)] static extern uint GetCaps(UIntPtr device,out WaveCaps caps,uint size);
        [DllImport("winmm.dll")] static extern uint waveOutOpen(out IntPtr handle,uint id,ref WaveFormat f,IntPtr callback,IntPtr instance,uint flags);
        [DllImport("winmm.dll")] static extern uint waveOutGetID(IntPtr handle,out uint id);
        [DllImport("winmm.dll")] static extern uint waveOutPrepareHeader(IntPtr handle,IntPtr header,uint size);
        [DllImport("winmm.dll")] static extern uint waveOutWrite(IntPtr handle,IntPtr header,uint size);
        [DllImport("winmm.dll")] static extern uint waveOutUnprepareHeader(IntPtr handle,IntPtr header,uint size);
        [DllImport("winmm.dll")] static extern uint waveOutReset(IntPtr handle);
        [DllImport("winmm.dll")] static extern uint waveOutClose(IntPtr handle);

        public static string DeviceName(uint id) {
            WaveCaps caps;
            return GetCaps(new UIntPtr(id),out caps,(uint)Marshal.SizeOf(typeof(WaveCaps)))==0 ? (caps.Name??"") : "";
        }
        public static bool IsCable(string name) {
            return name.Equals("CABLE Input",StringComparison.OrdinalIgnoreCase)
                || name.StartsWith("CABLE Input (VB-Audio",StringComparison.OrdinalIgnoreCase);
        }
        public static int FindCable() {
            for(uint i=0;i<waveOutGetNumDevs();i++)if(IsCable(DeviceName(i)))return (int)i;
            return -1;
        }
        static WaveFormat Format(){
            return new WaveFormat{FormatTag=1,Channels=2,SamplesPerSec=StreamFormat.Rate,BytesPerSec=StreamFormat.Rate*4,BlockAlign=4,BitsPerSample=16};
        }
        public static bool CanPlay(int id){
            if(id<0 || !IsCable(DeviceName((uint)id)))return false;
            IntPtr ignored;var f=Format();
            return waveOutOpen(out ignored,(uint)id,ref f,IntPtr.Zero,IntPtr.Zero,1)==0;
        }
        [DllImport("winmm.dll")] static extern uint waveOutPause(IntPtr handle);
        [DllImport("winmm.dll")] static extern uint waveOutRestart(IntPtr handle);
        // Reserve 160 ms at startup and let the driver consume it at its own clock.
        // Header capacity is separate from latency; spare slots absorb Wi-Fi bursts.
        public const int StartBlocks=16;
        const int Capacity=44,InQueue=0x10,CallbackEvent=0x50000;
        readonly LatencyRecovery recovery=new LatencyRecovery();
        sealed class Slot {public IntPtr Header,Data; public bool Prepared;}
        readonly List<Slot> slots=new List<Slot>(Capacity);
        readonly AutoResetEvent completed=new AutoResetEvent(false);
        IntPtr handle;
        int index,buffered;
        bool playing,disposed;
        public int Breaks {get;private set;}
        public int Refilled {get;private set;}
        public int Submitted {get;private set;}
        public int Pending {get;private set;}
        public int Trimmed {get;private set;}
        public WaveOutput() {
            int id=FindCable();
            if(id<0)throw new IOException("请检查 CABLE Input 是否已启用。");
            var f=Format();
            try {
                if(waveOutOpen(out handle,(uint)id,ref f,completed.SafeWaitHandle.DangerousGetHandle(),IntPtr.Zero,CallbackEvent)!=0)
                    throw new IOException("无法打开 CABLE Input，请检查是否被独占。");
                uint actual;
                if(waveOutGetID(handle,out actual)!=0 || !IsCable(DeviceName(actual)))
                    throw new IOException("虚拟音频设备发生变化，请检查 CABLE Input。");
                for(int i=0;i<Capacity;i++){
                    var block=new Slot();slots.Add(block);
                    block.Data=Marshal.AllocHGlobal(StreamFormat.FrameBytes);
                    block.Header=Marshal.AllocHGlobal((int)HeaderSize);
                    Marshal.StructureToPtr(new WaveHeader{Data=block.Data,Length=StreamFormat.FrameBytes},block.Header,false);
                    if(waveOutPrepareHeader(handle,block.Header,HeaderSize)!=0)throw new IOException("无法准备音频输出缓冲。");
                    block.Prepared=true;
                }
            } catch { Dispose();throw; }
        }
        bool Busy(int i){return (Marshal.ReadInt32(slots[i].Header,FlagOffset)&InQueue)!=0;}
        public bool Submit(byte[] block){
            if(block.Length!=StreamFormat.FrameBytes)throw new ArgumentException("Invalid audio block");
            if(disposed)throw new ObjectDisposedException("WaveOutput");
            if(playing && recovery.TrimQuiet(block,Pending)) {Trimmed++;return true;}
            // Never overwrite or skip a block still owned by the driver.
            if(Busy(index)){
                var started=System.Diagnostics.Stopwatch.StartNew();
                while(Busy(index)){
                    if(started.ElapsedMilliseconds>550)throw new IOException("虚拟音频设备没有响应，正在重新连接。");
                    completed.WaitOne(15);
                }
            }
            int last=(index+Capacity-1)%Capacity;
            if(playing && !Busy(last)){
                Breaks++; playing=false;buffered=0;recovery.Reset();
            }
            if(!playing && buffered==0 && waveOutPause(handle)!=0)
                throw new IOException("无法启动音频预缓冲。");
            var slot=slots[index];
            Marshal.Copy(block,0,slot.Data,StreamFormat.FrameBytes);
            if(waveOutWrite(handle,slot.Header,HeaderSize)!=0)throw new IOException("音频输出中断，请检查虚拟设备。");
            index=(index+1)%Capacity;
            Submitted++;
            if(!playing && ++buffered>=(Refilled==0 ? StartBlocks : 6)){
                if(waveOutRestart(handle)!=0)throw new IOException("音频输出无法恢复。");
                playing=true; Refilled++;
            }
            int pending=0;
            for(int offset=1;offset<=Capacity && Busy((index+Capacity-offset)%Capacity);offset++)pending++;
            Pending=pending;
            return true;
        }
        public void Clear(){
            if(handle!=IntPtr.Zero)waveOutReset(handle);
            playing=false;buffered=0;index=0;Pending=0;Refilled=0;recovery.Reset();
        }
        public void Dispose(){
            if(disposed)return;
            disposed=true;
            Clear();
            foreach(var s in slots){
                if(s.Prepared&&waveOutUnprepareHeader(handle,s.Header,HeaderSize)!=0)continue;
                if(s.Header!=IntPtr.Zero)Marshal.FreeHGlobal(s.Header);
                if(s.Data!=IntPtr.Zero)Marshal.FreeHGlobal(s.Data);
            }
            if(handle!=IntPtr.Zero){waveOutClose(handle);handle=IntPtr.Zero;}
            completed.Dispose();
        }
    }

    // After a long stall, remove accumulated *silence* only. Never cut speech.
    internal sealed class LatencyRecovery {
        int high,quiet;
        public void Reset() {high=quiet=0;}
        public bool TrimQuiet(byte[] pcm,int pending) {
            if(pending<=WaveOutput.StartBlocks+5){Reset();return false;}
            high=Math.Min(high+1,1000);
            if(high<45)return false;
            for(int i=0;i<pcm.Length;i+=2) {
                int sample=(short)(pcm[i]|pcm[i+1]<<8);
                if(sample>16 || sample< -16){quiet=0;return false;}
            }
            if(++quiet<6)return false;
            quiet=0;
            return true;
        }
    }
}
