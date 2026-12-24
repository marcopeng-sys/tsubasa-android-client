// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Private experimental extension for Yamabiko 90e58af... . No routing or secret access.
package mobile

import (
    "context"
    "errors"
    "net"
    "sync"
    "time"
    "github.com/AFK-in-RL/yamabiko/internal/netstack"
)
var direct struct{
    sync.Mutex
    inject func([]byte)
    close func()
    cancel context.CancelFunc
    done chan struct{}
}
func StartDirect(mtu int, flow PacketFlow) error {
    if flow==nil || mtu<576 || mtu>1500 { return errors.New("invalid direct adapter") }
    direct.Lock(); defer direct.Unlock()
    if direct.inject!=nil { return errors.New("direct stack already running") }
    ctx,cancel:=context.WithCancel(context.Background())
    stack,err:=netstack.New(uint32(mtu), &net.Dialer{Timeout:15*time.Second}, func(p []byte) error { flow.WritePacket(p); return nil })
    if err!=nil { cancel();return err }
    done:=make(chan struct{})
    direct.inject=func(p []byte){stack.Inject(p)}
    direct.close=func(){stack.Close()}
    direct.cancel,direct.done=cancel,done
    go func(){defer close(done);stack.Run(ctx)}()
    return nil
}
func InputDirect(packet []byte) {
    direct.Lock(); defer direct.Unlock()
    if direct.inject!=nil && len(packet)>0 {direct.inject(append([]byte(nil),packet...))}
}
func StopDirect() {
    direct.Lock(); defer direct.Unlock()
    if direct.inject==nil{return}
    direct.cancel()
    direct.close()
    <-direct.done
    direct.inject,direct.close,direct.cancel,direct.done=nil,nil,nil,nil
}
