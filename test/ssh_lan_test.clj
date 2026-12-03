(ns ssh-lan-test
  (:require [clojure.test :refer [deftest is]]
            [ssh-lan :as sut]))

(def ^:private gateway-route-text
  "   route to: 8.8.8.8\ndestination: default\n       mask: default\n    gateway: 192.168.1.1\n  interface: en0\n      flags: <UP,GATEWAY,DONE,STATIC,PRCLONING,GLOBAL>\n recvpipe  sendpipe  ssthresh  rtt,msec    rttvar  hopcount      mtu     expire\n       0         0         0         0         0         0      1500         0 \n")

(def ^:private lan-route-text
  "   route to: 192.168.1.51\ndestination: 192.168.1.51\n  interface: en0\n      flags: <UP,HOST,DONE,LLINFO,WASCLONED,IFSCOPE,IFREF>\n")

(def ^:private lan-address
  {:address/ip "192.168.1.51" :address/route (sut/parse-route lan-route-text)})

(deftest parse-connection
  (is (= {:connection/host "a-mac.local"
          :connection/proxy-jump nil
          :connection/proxy-command nil}
         (sut/parse-connection "user someone\nhostname a-mac.local\nport 22\n"))
      "The host is read, and settings ssh -G leaves out are nil")
  (is (= {:connection/host "laptop.local"
          :connection/proxy-jump "jump.example.com"
          :connection/proxy-command "nc evil.com 22"}
         (sut/parse-connection "hostname laptop.local\nproxyjump jump.example.com\nproxycommand nc evil.com 22\n"))
      "A jump host and a proxy command are read whole")
  (is (= "first.local" (:connection/host (sut/parse-connection "hostname first.local\nhostname second.local\n")))
      "The first value of a setting is the one ssh uses"))

(deftest parse-route
  (is (= {:route/interface "en0"
          :route/gateway "192.168.1.1"
          :route/flags #{"UP" "GATEWAY" "DONE" "STATIC" "PRCLONING" "GLOBAL"}}
         (sut/parse-route gateway-route-text))
      "A route through a gateway has the gateway and its flag")
  (is (= {:route/interface "en0"
          :route/gateway nil
          :route/flags #{"UP" "HOST" "DONE" "LLINFO" "WASCLONED" "IFSCOPE" "IFREF"}}
         (sut/parse-route lan-route-text))
      "A route on the LAN has no gateway")
  (is (= #{} (:route/flags (sut/parse-route "")))
      "No output gives no flags"))

(deftest local-route?
  (is (sut/local-route? (sut/parse-route lan-route-text))
      "An address reached directly on en0 is on the local network")
  (is (sut/local-route? {:route/interface "lo0" :route/flags #{"UP" "HOST" "LOCAL"}})
      "Loopback is on the local network")
  (is (not (sut/local-route? (sut/parse-route gateway-route-text)))
      "An address reached through a gateway isn't")
  (is (not (sut/local-route? {:route/interface "utun3" :route/flags #{"UP" "DONE"}}))
      "An address reached through a VPN tunnel isn't")
  (is (not (sut/local-route? {:route/flags #{}}))
      "No route isn't"))

(deftest refusal
  (is (nil? (sut/refusal {:connection/host "mini.local"
                          :connection/addresses [lan-address
                                                 {:address/ip "fe80::1%14" :address/link-local? true}]}))
      "A host with only local addresses is let through")
  (is (= "ssh-lan refuses evil.com: 8.8.8.8 is reached through the gateway 192.168.1.1, so it isn't on the local network."
         (sut/refusal {:connection/host "evil.com"
                       :connection/addresses [{:address/ip "8.8.8.8" :address/route (sut/parse-route gateway-route-text)}]}))
      "A host behind the gateway is refused")
  (is (some? (sut/refusal {:connection/host "split.local"
                           :connection/addresses [lan-address
                                                  {:address/ip "8.8.8.8" :address/route (sut/parse-route gateway-route-text)}]}))
      "One address outside is enough to refuse")
  (is (= "ssh-lan refuses tail: 100.101.102.103 is reached through the tunnel interface utun3, so it isn't on the local network."
         (sut/refusal {:connection/host "tail"
                       :connection/addresses [{:address/ip "100.101.102.103"
                                               :address/route {:route/interface "utun3" :route/flags #{"UP" "DONE"}}}]}))
      "A host through a VPN tunnel is refused")
  (is (= "ssh-lan refuses laptop.local: the connection goes through the jump host jump.example.com."
         (sut/refusal {:connection/host "laptop.local"
                       :connection/proxy-jump "jump.example.com"
                       :connection/addresses [lan-address]}))
      "A jump host is refused, also in front of a local host")
  (is (= "ssh-lan refuses orb: the connection goes through the proxy command nc evil.com 22."
         (sut/refusal {:connection/host "orb"
                       :connection/proxy-command "nc evil.com 22"
                       :connection/addresses [lan-address]}))
      "A proxy command is refused, also in front of a local host")
  (is (= "ssh-lan can't resolve nowhere.local."
         (sut/refusal {:connection/host "nowhere.local" :connection/addresses []}))
      "A host that doesn't resolve is refused"))
