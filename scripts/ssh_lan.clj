(ns ssh-lan
  "Runs ssh when the connection goes to a host on the local network."
  (:require [babashka.process :as p]
            [clojure.string :as str]))

(def ^:private tunnel-interface #"(utun|ipsec|ppp|tun|tap|gif|stf)\d*")

(defn parse-connection
  "The host, jump host and proxy command in `ssh -G` output."
  [text]
  (let [settings (reduce (fn [acc line]
                           (let [[k v] (str/split line #" " 2)]
                             (if (contains? acc k) acc (assoc acc k v))))
                         {}
                         (str/split-lines text))]
    {:connection/host (get settings "hostname")
     :connection/proxy-jump (get settings "proxyjump")
     :connection/proxy-command (get settings "proxycommand")}))

(defn parse-route
  "The interface, gateway and flags in `route -n get` output."
  [text]
  (let [fields (into {}
                     (keep (fn [line]
                             (when-let [[_ k v] (re-matches #"\s*([a-z ]+):\s*(.*?)\s*" line)]
                               [k v])))
                     (str/split-lines text))]
    {:route/interface (get fields "interface")
     :route/gateway (get fields "gateway")
     :route/flags (set (some-> (get fields "flags")
                               (->> (re-find #"<(.*)>"))
                               second
                               (str/split #",")))}))

(defn local-route?
  "True when the route reaches its address directly on an interface that isn't a tunnel."
  [{:route/keys [interface gateway flags]}]
  (boolean (and interface
                (not gateway)
                (not (contains? flags "GATEWAY"))
                (not (re-matches tunnel-interface interface)))))

(defn- route-reason
  [{:route/keys [interface gateway]}]
  (cond
    gateway (str "through the gateway " gateway)
    (and interface (re-matches tunnel-interface interface)) (str "through the tunnel interface " interface)
    :else "without a route on the local network"))

(defn refusal
  "The reason ssh-lan refuses `connection`, or nil when it goes to a host on the local network."
  [{:connection/keys [host proxy-jump proxy-command addresses]}]
  (let [outside (remove (fn [{:address/keys [link-local? route]}]
                          (or link-local? (local-route? route)))
                        addresses)]
    (cond
      proxy-jump (str "ssh-lan refuses " host ": the connection goes through the jump host " proxy-jump ".")
      proxy-command (str "ssh-lan refuses " host ": the connection goes through the proxy command " proxy-command ".")
      (empty? addresses) (str "ssh-lan can't resolve " host ".")
      (seq outside) (let [{:address/keys [ip route]} (first outside)]
                      (str "ssh-lan refuses " host ": " ip " is reached " (route-reason route)
                           ", so it isn't on the local network.")))))

(defn- route-text
  [^java.net.InetAddress address]
  (let [ip (str/replace (.getHostAddress address) #"%.*" "")
        family (if (instance? java.net.Inet6Address address) ["-inet6"] [])]
    (:out (apply p/shell {:out :string :continue true} (concat ["route" "-n" "get"] family [ip])))))

(defn- gather-addresses
  [host]
  (try
    (mapv (fn [^java.net.InetAddress address]
            (let [link-local? (and (instance? java.net.Inet6Address address)
                                   (or (.isLinkLocalAddress address)
                                       (.isLoopbackAddress address)))]
              (cond-> {:address/ip (.getHostAddress address)
                       :address/link-local? link-local?}
                (not link-local?) (assoc :address/route (parse-route (route-text address))))))
          (java.net.InetAddress/getAllByName host))
    (catch java.net.UnknownHostException _
      [])))

(defn connection
  "Where ssh would connect with `args`, read from `ssh -G`, with the host's addresses and their routes."
  [args]
  (let [{:keys [exit out err]} (apply p/shell {:out :string :err :string :continue true} "ssh" "-G" args)]
    (if (zero? exit)
      (let [{:connection/keys [host] :as parsed} (parse-connection out)]
        (assoc parsed :connection/addresses (gather-addresses host)))
      {:connection/ssh-error err
       :connection/exit exit})))

(defn- fail!
  [message exit]
  (binding [*out* *err*]
    (print message)
    (flush))
  (System/exit exit))

(defn exec!
  "Runs ssh with `args` when the connection goes to a host on the local network and exits with its status, otherwise prints why and exits with 255."
  [args]
  (let [{:connection/keys [ssh-error exit] :as conn} (connection args)
        reason (when-not ssh-error (refusal conn))]
    (cond
      ssh-error (fail! ssh-error exit)
      reason (fail! (str reason "\n") 255)
      :else (System/exit (:exit (apply p/shell {:continue true} "ssh" args))))))

(comment
  (connection ["someone@a-mac.local" "uname" "-a"])
  (refusal (connection ["someone@a-mac.local"]))
  (local-route? (parse-route "  interface: en0\n      flags: <UP,HOST,DONE>\n"))
  :rcf)
