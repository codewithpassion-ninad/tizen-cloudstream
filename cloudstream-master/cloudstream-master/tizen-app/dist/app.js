"use strict";

(() => {
  // node_modules/preact/dist/preact.module.js
  var n;
  var l;
  var u;
  var t;
  var i;
  var r;
  var o;
  var e;
  var f;
  var c;
  var a;
  var s;
  var h;
  var p;
  var v;
  var y;
  var d = {};
  var w = [];
  var _ = /acit|ex(?:s|g|n|p|$)|rph|grid|ows|mnc|ntw|ine[ch]|zoo|^ord|itera/i;
  var g = Array.isArray;
  function m(n2, l3) {
    for (var u3 in l3) n2[u3] = l3[u3];
    return n2;
  }
  function b(n2) {
    n2 && n2.parentNode && n2.parentNode.removeChild(n2);
  }
  function k(l3, u3, t3) {
    var i3,
      r3,
      o3,
      e3 = {};
    for (o3 in u3) "key" == o3 ? i3 = u3[o3] : "ref" == o3 ? r3 = u3[o3] : e3[o3] = u3[o3];
    if (arguments.length > 2 && (e3.children = arguments.length > 3 ? n.call(arguments, 2) : t3), "function" == typeof l3 && null != l3.defaultProps) for (o3 in l3.defaultProps) void 0 === e3[o3] && (e3[o3] = l3.defaultProps[o3]);
    return x(l3, e3, i3, r3, null);
  }
  function x(n2, t3, i3, r3, o3) {
    var e3 = {
      type: n2,
      props: t3,
      key: i3,
      ref: r3,
      __k: null,
      __: null,
      __b: 0,
      __e: null,
      __c: null,
      constructor: void 0,
      __v: null == o3 ? ++u : o3,
      __i: -1,
      __u: 0
    };
    return null == o3 && null != l.vnode && l.vnode(e3), e3;
  }
  function S(n2) {
    return n2.children;
  }
  function C(n2, l3) {
    this.props = n2, this.context = l3;
  }
  function $(n2, l3) {
    if (null == l3) return n2.__ ? $(n2.__, n2.__i + 1) : null;
    for (var u3; l3 < n2.__k.length; l3++) if (null != (u3 = n2.__k[l3]) && null != u3.__e) return u3.__e;
    return "function" == typeof n2.type ? $(n2) : null;
  }
  function I(n2) {
    if (n2.__P && n2.__d) {
      var u3 = n2.__v,
        t3 = u3.__e,
        i3 = [],
        r3 = [],
        o3 = m({}, u3);
      o3.__v = u3.__v + 1, l.vnode && l.vnode(o3), q(n2.__P, o3, u3, n2.__n, n2.__P.namespaceURI, 32 & u3.__u ? [t3] : null, i3, null == t3 ? $(u3) : t3, !!(32 & u3.__u), r3), o3.__v = u3.__v, o3.__.__k[o3.__i] = o3, D(i3, o3, r3), u3.__e = u3.__ = null, o3.__e != t3 && P(o3);
    }
  }
  function P(n2) {
    if (null != (n2 = n2.__) && null != n2.__c) return n2.__e = n2.__c.base = null, n2.__k.some(function (l3) {
      if (null != l3 && null != l3.__e) return n2.__e = n2.__c.base = l3.__e;
    }), P(n2);
  }
  function A(n2) {
    (!n2.__d && (n2.__d = true) && i.push(n2) && !H.__r++ || r != l.debounceRendering) && ((r = l.debounceRendering) || o)(H);
  }
  function H() {
    try {
      for (var n2, l3 = 1; i.length;) i.length > l3 && i.sort(e), n2 = i.shift(), l3 = i.length, I(n2);
    } finally {
      i.length = H.__r = 0;
    }
  }
  function L(n2, l3, u3, t3, i3, r3, o3, e3, f3, c3, a3) {
    var s3,
      h3,
      p3,
      v3,
      y3,
      _2,
      g2 = t3 && t3.__k || w,
      m3 = l3.length;
    for (f3 = T(u3, l3, g2, f3, m3), s3 = 0; s3 < m3; s3++) null != (p3 = u3.__k[s3]) && (h3 = -1 != p3.__i && g2[p3.__i] || d, p3.__i = s3, _2 = q(n2, p3, h3, i3, r3, o3, e3, f3, c3, a3), v3 = p3.__e, p3.ref && h3.ref != p3.ref && (h3.ref && J(h3.ref, null, p3), a3.push(p3.ref, p3.__c || v3, p3)), null == y3 && null != v3 && (y3 = v3), 4 & p3.__u ? (f3 = j(p3, f3, n2), h3.__e && (h3.__e = null)) : "function" == typeof p3.type && void 0 !== _2 ? f3 = _2 : v3 && (f3 = v3.nextSibling), p3.__u &= -7);
    return u3.__e = y3, f3;
  }
  function T(n2, l3, u3, t3, i3) {
    var r3,
      o3,
      e3,
      f3,
      c3,
      a3 = u3.length,
      s3 = a3,
      h3 = 0;
    for (n2.__k = new Array(i3), r3 = 0; r3 < i3; r3++) null != (o3 = l3[r3]) && "boolean" != typeof o3 && "function" != typeof o3 ? ("string" == typeof o3 || "number" == typeof o3 || "bigint" == typeof o3 || o3.constructor == String ? o3 = n2.__k[r3] = x(null, o3, null, null, null) : g(o3) ? o3 = n2.__k[r3] = x(S, {
      children: o3
    }, null, null, null) : void 0 === o3.constructor && o3.__b > 0 ? o3 = n2.__k[r3] = x(o3.type, o3.props, o3.key, o3.ref ? o3.ref : null, o3.__v) : n2.__k[r3] = o3, f3 = r3 + h3, o3.__ = n2, o3.__b = n2.__b + 1, e3 = null, -1 != (c3 = o3.__i = O(o3, u3, f3, s3)) && (s3--, (e3 = u3[c3]) && (e3.__u |= 2)), null == e3 || null == e3.__v ? (-1 == c3 && (i3 > a3 ? h3-- : i3 < a3 && h3++), "function" != typeof o3.type && (o3.__u |= 4)) : c3 != f3 && (c3 == f3 - 1 ? h3-- : c3 == f3 + 1 ? h3++ : (c3 > f3 ? h3-- : h3++, o3.__u |= 4))) : n2.__k[r3] = null;
    if (s3) for (r3 = 0; r3 < a3; r3++) null != (e3 = u3[r3]) && 0 == (2 & e3.__u) && (e3.__e == t3 && (t3 = $(e3)), K(e3, e3));
    return t3;
  }
  function j(n2, l3, u3) {
    var t3, i3;
    if ("function" == typeof n2.type) {
      for (t3 = n2.__k, i3 = 0; t3 && i3 < t3.length; i3++) t3[i3] && (t3[i3].__ = n2, l3 = j(t3[i3], l3, u3));
      return l3;
    }
    n2.__e != l3 && (l3 && n2.type && !l3.parentNode && (l3 = $(n2)), l3 = u3.insertBefore(n2.__e, l3 || null));
    do {
      l3 = l3 && l3.nextSibling;
    } while (null != l3 && 8 == l3.nodeType);
    return l3;
  }
  function O(n2, l3, u3, t3) {
    var i3,
      r3,
      o3,
      e3 = n2.key,
      f3 = n2.type,
      c3 = l3[u3],
      a3 = null != c3 && 0 == (2 & c3.__u);
    if (null === c3 && null == e3 || a3 && e3 == c3.key && f3 == c3.type) return u3;
    if (t3 > (a3 ? 1 : 0)) {
      for (i3 = u3 - 1, r3 = u3 + 1; i3 >= 0 || r3 < l3.length;) if (null != (c3 = l3[o3 = i3 >= 0 ? i3-- : r3++]) && 0 == (2 & c3.__u) && e3 == c3.key && f3 == c3.type) return o3;
    }
    return -1;
  }
  function z(n2, l3, u3) {
    "-" == l3[0] ? n2.setProperty(l3, null == u3 ? "" : u3) : n2[l3] = null == u3 ? "" : "number" != typeof u3 || _.test(l3) ? u3 : u3 + "px";
  }
  function N(n2, l3, u3, t3, i3) {
    var r3, o3;
    n: if ("style" == l3) {
      if ("string" == typeof u3) n2.style.cssText = u3;else {
        if ("string" == typeof t3 && (n2.style.cssText = t3 = ""), t3) for (l3 in t3) u3 && l3 in u3 || z(n2.style, l3, "");
        if (u3) for (l3 in u3) t3 && u3[l3] == t3[l3] || z(n2.style, l3, u3[l3]);
      }
    } else if ("o" == l3[0] && "n" == l3[1]) r3 = l3 != (l3 = l3.replace(s, "$1")), o3 = l3.toLowerCase(), l3 = o3 in n2 || "onFocusOut" == l3 || "onFocusIn" == l3 ? o3.slice(2) : l3.slice(2), n2.l || (n2.l = {}), n2.l[l3 + r3] = u3, u3 ? t3 ? u3[a] = t3[a] : (u3[a] = h, n2.addEventListener(l3, r3 ? v : p, r3)) : n2.removeEventListener(l3, r3 ? v : p, r3);else {
      if ("http://www.w3.org/2000/svg" == i3) l3 = l3.replace(/xlink(H|:h)/, "h").replace(/sName$/, "s");else if ("width" != l3 && "height" != l3 && "href" != l3 && "list" != l3 && "form" != l3 && "tabIndex" != l3 && "download" != l3 && "rowSpan" != l3 && "colSpan" != l3 && "role" != l3 && "popover" != l3 && l3 in n2) try {
        n2[l3] = null == u3 ? "" : u3;
        break n;
      } catch (n3) {}
      "function" == typeof u3 || (null == u3 || false === u3 && "-" != l3[4] ? n2.removeAttribute(l3) : n2.setAttribute(l3, "popover" == l3 && 1 == u3 ? "" : u3));
    }
  }
  function V(n2) {
    return function (u3) {
      if (this.l) {
        var t3 = this.l[u3.type + n2];
        if (null == u3[c]) u3[c] = h++;else if (u3[c] < t3[a]) return;
        return t3(l.event ? l.event(u3) : u3);
      }
    };
  }
  function q(n2, u3, t3, i3, r3, o3, e3, f3, c3, a3) {
    var s3,
      h3,
      p3,
      v3,
      y3,
      d3,
      _2,
      k3,
      x2,
      M,
      I2,
      P2,
      A3,
      H2,
      T3,
      j3,
      F = u3.type;
    if (void 0 !== u3.constructor) return null;
    128 & t3.__u && (c3 = !!(32 & t3.__u), o3 = [f3 = u3.__e = t3.__e]), (s3 = l.__b) && s3(u3);
    n: if ("function" == typeof F) {
      h3 = e3.length;
      try {
        if (x2 = u3.props, M = F.prototype && F.prototype.render, I2 = (s3 = F.contextType) && i3[s3.__c], P2 = s3 ? I2 ? I2.props.value : s3.__ : i3, t3.__c ? k3 = (p3 = u3.__c = t3.__c).__ = p3.__E : (M ? u3.__c = p3 = new F(x2, P2) : (u3.__c = p3 = new C(x2, P2), p3.constructor = F, p3.render = Q), I2 && I2.sub(p3), p3.state || (p3.state = {}), p3.__n = i3, v3 = p3.__d = true, p3.__h = [], p3._sb = []), M && null == p3.__s && (p3.__s = p3.state), M && null != F.getDerivedStateFromProps && (p3.__s == p3.state && (p3.__s = m({}, p3.__s)), m(p3.__s, F.getDerivedStateFromProps(x2, p3.__s))), y3 = p3.props, d3 = p3.state, p3.__v = u3, v3) M && null == F.getDerivedStateFromProps && null != p3.componentWillMount && p3.componentWillMount(), M && null != p3.componentDidMount && p3.__h.push(p3.componentDidMount);else {
          if (M && null == F.getDerivedStateFromProps && x2 !== y3 && null != p3.componentWillReceiveProps && p3.componentWillReceiveProps(x2, P2), u3.__v == t3.__v || !p3.__e && null != p3.shouldComponentUpdate && false === p3.shouldComponentUpdate(x2, p3.__s, P2)) {
            u3.__v != t3.__v && (p3.props = x2, p3.state = p3.__s, p3.__d = false), u3.__e = t3.__e, u3.__k = t3.__k, u3.__k.some(function (n3) {
              n3 && (n3.__ = u3);
            }), w.push.apply(p3.__h, p3._sb), p3._sb = [], p3.__h.length && e3.push(p3), f3 = $(t3);
            break n;
          }
          null != p3.componentWillUpdate && p3.componentWillUpdate(x2, p3.__s, P2), M && null != p3.componentDidUpdate && p3.__h.push(function () {
            p3.componentDidUpdate(y3, d3, _2);
          });
        }
        if (p3.context = P2, p3.props = x2, p3.__P = n2, p3.__e = false, A3 = l.__r, H2 = 0, M) p3.state = p3.__s, p3.__d = false, A3 && A3(u3), s3 = p3.render(p3.props, p3.state, p3.context), w.push.apply(p3.__h, p3._sb), p3._sb = [];else do {
          p3.__d = false, A3 && A3(u3), s3 = p3.render(p3.props, p3.state, p3.context), p3.state = p3.__s;
        } while (p3.__d && ++H2 < 25);
        p3.state = p3.__s, null != p3.getChildContext && (i3 = m(m({}, i3), p3.getChildContext())), M && !v3 && null != p3.getSnapshotBeforeUpdate && (_2 = p3.getSnapshotBeforeUpdate(y3, d3)), T3 = null != s3 && s3.type === S && null == s3.key ? E(s3.props.children) : s3, f3 = L(n2, g(T3) ? T3 : [T3], u3, t3, i3, r3, o3, e3, f3, c3, a3), p3.base = u3.__e, u3.__u &= -161, p3.__h.length && e3.push(p3), k3 && (p3.__E = p3.__ = null);
      } catch (n3) {
        if (e3.length = h3, u3.__v = null, c3 || null != o3) {
          if (n3.then) {
            for (u3.__u |= c3 ? 160 : 128; f3 && 8 == f3.nodeType && f3.nextSibling;) f3 = f3.nextSibling;
            null != o3 && (o3[o3.indexOf(f3)] = null), u3.__e = f3;
          } else if (null != o3) for (j3 = o3.length; j3--;) b(o3[j3]);
        } else u3.__e = t3.__e;
        null == u3.__k && (u3.__k = t3.__k || []), n3.then || B(u3), l.__e(n3, u3, t3);
      }
    } else null == o3 && u3.__v == t3.__v ? (u3.__k = t3.__k, u3.__e = t3.__e) : f3 = u3.__e = G(t3.__e, u3, t3, i3, r3, o3, e3, c3, a3);
    return (s3 = l.diffed) && s3(u3), 128 & u3.__u ? void 0 : f3;
  }
  function B(n2) {
    n2 && (n2.__c && (n2.__c.__e = true), n2.__k && n2.__k.some(B));
  }
  function D(n2, u3, t3) {
    for (var i3 = 0; i3 < t3.length; i3++) J(t3[i3], t3[++i3], t3[++i3]);
    l.__c && l.__c(u3, n2), n2.some(function (u4) {
      try {
        n2 = u4.__h, u4.__h = [], n2.some(function (n3) {
          n3.call(u4);
        });
      } catch (n3) {
        l.__e(n3, u4.__v);
      }
    });
  }
  function E(n2) {
    return "object" != typeof n2 || null == n2 || n2.__b > 0 ? n2 : g(n2) ? n2.map(E) : void 0 !== n2.constructor ? null : m({}, n2);
  }
  function G(u3, t3, i3, r3, o3, e3, f3, c3, a3) {
    var s3,
      h3,
      p3,
      v3,
      y3,
      w3,
      _2,
      m3 = i3.props || d,
      k3 = t3.props,
      x2 = t3.type;
    if ("svg" == x2 ? o3 = "http://www.w3.org/2000/svg" : "math" == x2 ? o3 = "http://www.w3.org/1998/Math/MathML" : o3 || (o3 = "http://www.w3.org/1999/xhtml"), null != e3) {
      for (s3 = 0; s3 < e3.length; s3++) if ((y3 = e3[s3]) && "setAttribute" in y3 == !!x2 && (x2 ? y3.localName == x2 : 3 == y3.nodeType)) {
        u3 = y3, e3[s3] = null;
        break;
      }
    }
    if (null == u3) {
      if (null == x2) return document.createTextNode(k3);
      u3 = document.createElementNS(o3, x2, k3.is && k3), c3 && (l.__m && l.__m(t3, e3), c3 = false), e3 = null;
    }
    if (null == x2) m3 === k3 || c3 && u3.data == k3 || (u3.data = k3);else {
      if (e3 = "textarea" == x2 && null != k3.defaultValue ? null : e3 && n.call(u3.childNodes), !c3 && null != e3) for (m3 = {}, s3 = 0; s3 < u3.attributes.length; s3++) m3[(y3 = u3.attributes[s3]).name] = y3.value;
      for (s3 in m3) y3 = m3[s3], "dangerouslySetInnerHTML" == s3 ? p3 = y3 : "children" == s3 || s3 in k3 || "value" == s3 && "defaultValue" in k3 || "checked" == s3 && "defaultChecked" in k3 || N(u3, s3, null, y3, o3);
      for (s3 in k3) y3 = k3[s3], "children" == s3 ? v3 = y3 : "dangerouslySetInnerHTML" == s3 ? h3 = y3 : "value" == s3 ? w3 = y3 : "checked" == s3 ? _2 = y3 : c3 && "function" != typeof y3 || m3[s3] === y3 || N(u3, s3, y3, m3[s3], o3);
      if (h3) c3 || p3 && (h3.__html == p3.__html || h3.__html == u3.innerHTML) || (u3.innerHTML = h3.__html), t3.__k = [];else if (p3 && (u3.innerHTML = ""), L("template" == t3.type ? u3.content : u3, g(v3) ? v3 : [v3], t3, i3, r3, "foreignObject" == x2 ? "http://www.w3.org/1999/xhtml" : o3, e3, f3, e3 ? e3[0] : i3.__k && $(i3, 0), c3, a3), null != e3) for (s3 = e3.length; s3--;) b(e3[s3]);
      c3 && "textarea" != x2 || (s3 = "value", "progress" == x2 && null == w3 ? u3.removeAttribute("value") : null != w3 && (w3 !== u3[s3] || "progress" == x2 && !w3 || "option" == x2 && w3 != m3[s3]) && N(u3, s3, w3, m3[s3], o3), s3 = "checked", null != _2 && _2 != u3[s3] && N(u3, s3, _2, m3[s3], o3));
    }
    return u3;
  }
  function J(n2, u3, t3) {
    try {
      if ("function" == typeof n2) {
        var i3 = "function" == typeof n2.__u;
        i3 && n2.__u(), i3 && null == u3 || (n2.__u = n2(u3));
      } else n2.current = u3;
    } catch (n3) {
      l.__e(n3, t3);
    }
  }
  function K(n2, u3, t3) {
    var i3, r3;
    if (l.unmount && l.unmount(n2), (i3 = n2.ref) && (i3.current && i3.current != n2.__e || J(i3, null, u3)), null != (i3 = n2.__c)) {
      if (i3.componentWillUnmount) try {
        i3.componentWillUnmount();
      } catch (n3) {
        l.__e(n3, u3);
      }
      i3.base = i3.__P = i3.__n = null;
    }
    if (i3 = n2.__k) for (r3 = 0; r3 < i3.length; r3++) i3[r3] && K(i3[r3], u3, t3 || "function" != typeof n2.type);
    t3 || b(n2.__e), n2.__c = n2.__ = n2.__e = void 0;
  }
  function Q(n2, l3, u3) {
    return this.constructor(n2, u3);
  }
  function R(u3, t3, i3) {
    var r3, o3, e3, f3;
    t3 == document && (t3 = document.documentElement), l.__ && l.__(u3, t3), o3 = (r3 = "function" == typeof i3) ? null : i3 && i3.__k || t3.__k, e3 = [], f3 = [], q(t3, u3 = (!r3 && i3 || t3).__k = k(S, null, [u3]), o3 || d, d, t3.namespaceURI, !r3 && i3 ? [i3] : o3 ? null : t3.firstChild ? n.call(t3.childNodes) : null, e3, !r3 && i3 ? i3 : o3 ? o3.__e : t3.firstChild, r3, f3), D(e3, u3, f3), u3.props.children = null;
  }
  n = w.slice, l = {
    __e: function (n2, l3, u3, t3) {
      for (var i3, r3, o3; l3 = l3.__;) if ((i3 = l3.__c) && !i3.__) try {
        if ((r3 = i3.constructor) && null != r3.getDerivedStateFromError && (i3.setState(r3.getDerivedStateFromError(n2)), o3 = i3.__d), null != i3.componentDidCatch && (i3.componentDidCatch(n2, t3 || {}), o3 = i3.__d), o3) return i3.__E = i3;
      } catch (l4) {
        n2 = l4;
      }
      throw n2;
    }
  }, u = 0, t = function (n2) {
    return null != n2 && void 0 === n2.constructor;
  }, C.prototype.setState = function (n2, l3) {
    var u3;
    u3 = null != this.__s && this.__s != this.state ? this.__s : this.__s = m({}, this.state), "function" == typeof n2 && (n2 = n2(m({}, u3), this.props)), n2 && m(u3, n2), null != n2 && this.__v && (l3 && this._sb.push(l3), A(this));
  }, C.prototype.forceUpdate = function (n2) {
    this.__v && (this.__e = true, n2 && this.__h.push(n2), A(this));
  }, C.prototype.render = S, i = [], o = "function" == typeof Promise ? Promise.prototype.then.bind(Promise.resolve()) : setTimeout, e = function (n2, l3) {
    return n2.__v.__b - l3.__v.__b;
  }, H.__r = 0, f = Math.random().toString(8), c = "__d" + f, a = "__a" + f, s = /(PointerCapture)$|Capture$/i, h = 0, p = V(false), v = V(true), y = 0;

  // node_modules/preact/hooks/dist/hooks.module.js
  var t2;
  var r2;
  var u2;
  var i2;
  var o2 = 0;
  var f2 = [];
  var c2 = l;
  var e2 = c2.__b;
  var a2 = c2.__r;
  var v2 = c2.diffed;
  var l2 = c2.__c;
  var m2 = c2.unmount;
  var p2 = c2.__;
  function s2(n2, t3) {
    c2.__h && c2.__h(r2, n2, o2 || t3), o2 = 0;
    var u3 = r2.__H || (r2.__H = {
      __: [],
      __h: []
    });
    return n2 >= u3.__.length && u3.__.push({}), u3.__[n2];
  }
  function d2(n2) {
    return o2 = 1, y2(D2, n2);
  }
  function y2(n2, u3, i3) {
    var o3 = s2(t2++, 2);
    if (o3.t = n2, !o3.__c && (o3.__ = [i3 ? i3(u3) : D2(void 0, u3), function (n3) {
      var t3 = o3.__N ? o3.__N[0] : o3.__[0],
        r3 = o3.t(t3, n3);
      t3 !== r3 && (o3.__N = [r3, o3.__[1]], o3.__c.setState({}));
    }], o3.__c = r2, !r2.__f)) {
      var f3 = function (n3, t3, r3) {
        if (!o3.__c.__H) return true;
        var u4 = false,
          i4 = o3.__c.props !== n3;
        if (o3.__c.__H.__.some(function (n4) {
          if (n4.__N) {
            u4 = true;
            var t4 = n4.__[0];
            n4.__ = n4.__N, n4.__N = void 0, t4 !== n4.__[0] && (i4 = true);
          }
        }), c3) {
          var f4 = c3.call(this, n3, t3, r3);
          return u4 ? f4 || i4 : f4;
        }
        return !u4 || i4;
      };
      r2.__f = true;
      var c3 = r2.shouldComponentUpdate,
        e3 = r2.componentWillUpdate;
      r2.componentWillUpdate = function (n3, t3, r3) {
        if (this.__e) {
          var u4 = c3;
          c3 = void 0, f3(n3, t3, r3), c3 = u4;
        }
        e3 && e3.call(this, n3, t3, r3);
      }, r2.shouldComponentUpdate = f3;
    }
    return o3.__N || o3.__;
  }
  function h2(n2, u3) {
    var i3 = s2(t2++, 3);
    !c2.__s && C2(i3.__H, u3) && (i3.__ = n2, i3.u = u3, r2.__H.__h.push(i3));
  }
  function A2(n2) {
    return o2 = 5, T2(function () {
      return {
        current: n2
      };
    }, []);
  }
  function T2(n2, r3) {
    var u3 = s2(t2++, 7);
    return C2(u3.__H, r3) && (u3.__ = n2(), u3.__H = r3, u3.__h = n2), u3.__;
  }
  function q2(n2, t3) {
    return o2 = 8, T2(function () {
      return n2;
    }, t3);
  }
  function j2() {
    for (var n2; n2 = f2.shift();) {
      var t3 = n2.__H;
      if (n2.__P && t3) try {
        t3.__h.some(z2), t3.__h.some(B2), t3.__h = [];
      } catch (r3) {
        t3.__h = [], c2.__e(r3, n2.__v);
      }
    }
  }
  c2.__b = function (n2) {
    r2 = null, e2 && e2(n2);
  }, c2.__ = function (n2, t3) {
    n2 && t3.__k && t3.__k.__m && (n2.__m = t3.__k.__m), p2 && p2(n2, t3);
  }, c2.__r = function (n2) {
    a2 && a2(n2), t2 = 0;
    var i3 = (r2 = n2.__c).__H;
    i3 && (u2 === r2 ? (i3.__h = [], r2.__h = [], i3.__.some(function (n3) {
      n3.__N && (n3.__ = n3.__N), n3.u = n3.__N = void 0;
    })) : (i3.__h.some(z2), i3.__h.some(B2), i3.__h = [], t2 = 0)), u2 = r2;
  }, c2.diffed = function (n2) {
    v2 && v2(n2);
    var t3 = n2.__c;
    t3 && t3.__H && (t3.__H.__h.length && (1 !== f2.push(t3) && i2 === c2.requestAnimationFrame || ((i2 = c2.requestAnimationFrame) || w2)(j2)), t3.__H.__.some(function (n3) {
      n3.u && (n3.__H = n3.u, n3.u = void 0);
    })), u2 = r2 = null;
  }, c2.__c = function (n2, t3) {
    t3.some(function (n3) {
      try {
        n3.__h.some(z2), n3.__h = n3.__h.filter(function (n4) {
          return !n4.__ || B2(n4);
        });
      } catch (r3) {
        t3.some(function (n4) {
          n4.__h && (n4.__h = []);
        }), t3 = [], c2.__e(r3, n3.__v);
      }
    }), l2 && l2(n2, t3);
  }, c2.unmount = function (n2) {
    m2 && m2(n2);
    var t3,
      r3 = n2.__c;
    r3 && r3.__H && (r3.__H.__.some(function (n3) {
      try {
        z2(n3);
      } catch (n4) {
        t3 = n4;
      }
    }), r3.__H = void 0, t3 && c2.__e(t3, r3.__v));
  };
  var k2 = "function" == typeof requestAnimationFrame;
  function w2(n2) {
    var t3,
      r3 = function () {
        clearTimeout(u3), k2 && cancelAnimationFrame(t3), setTimeout(n2);
      },
      u3 = setTimeout(r3, 35);
    k2 && (t3 = requestAnimationFrame(r3));
  }
  function z2(n2) {
    var t3 = r2,
      u3 = n2.__c;
    "function" == typeof u3 && (n2.__c = void 0, u3()), r2 = t3;
  }
  function B2(n2) {
    var t3 = r2;
    n2.__c = n2.__(), r2 = t3;
  }
  function C2(n2, t3) {
    return !n2 || n2.length !== t3.length || t3.some(function (t4, r3) {
      return t4 !== n2[r3];
    });
  }
  function D2(n2, t3) {
    return "function" == typeof t3 ? t3(n2) : t3;
  }

  // src/api/client.ts
  var STORAGE_KEY = "cs_tizen_server_url";
  var PREFS_STORAGE_KEY = "cs_tizen_preferences";
  var SEARCH_HISTORY_KEY = "cs_tizen_search_history";
  var DEFAULT_PORT = "8095";
  var DEFAULT_SUBTITLE_APPEARANCE = {
    fontSize: "medium",
    color: "#FFFFFF",
    background: "translucent",
    defaultDelayMs: 0
  };
  var DEFAULT_PROFILE_PREFERENCES = {
    region: "IN",
    preferredLang: "en",
    subtitleLang: "en",
    autoplayNext: true,
    subtitle: {
      ...DEFAULT_SUBTITLE_APPEARANCE
    }
  };
  function loadLocalPreferences() {
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        const raw = window.localStorage.getItem(PREFS_STORAGE_KEY);
        if (raw) {
          const parsed = JSON.parse(raw);
          return mergePreferences(DEFAULT_PROFILE_PREFERENCES, parsed);
        }
      }
    } catch (e3) {}
    return {
      ...DEFAULT_PROFILE_PREFERENCES,
      subtitle: {
        ...DEFAULT_SUBTITLE_APPEARANCE
      }
    };
  }
  function saveLocalPreferences(prefs) {
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        window.localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(prefs));
      }
    } catch (e3) {}
  }
  function parseProfilePreferences(profile) {
    const local = loadLocalPreferences();
    if (!profile) return local;
    let parsedStyle = {};
    if (profile.subtitleStyle) {
      try {
        parsedStyle = JSON.parse(profile.subtitleStyle);
      } catch (e3) {
        parsedStyle = {};
      }
    }
    const subRaw = parsedStyle.subtitle || parsedStyle;
    return {
      region: parsedStyle.region || local.region || "IN",
      preferredLang: profile.preferredLang || local.preferredLang || "en",
      subtitleLang: profile.subtitleLang !== void 0 && profile.subtitleLang !== null ? profile.subtitleLang : local.subtitleLang,
      autoplayNext: typeof parsedStyle.autoplayNext === "boolean" ? parsedStyle.autoplayNext : local.autoplayNext,
      subtitle: {
        fontSize: subRaw.fontSize === "small" || subRaw.fontSize === "large" ? subRaw.fontSize : local.subtitle.fontSize,
        color: typeof subRaw.color === "string" && subRaw.color ? subRaw.color : local.subtitle.color,
        background: subRaw.background === "none" || subRaw.background === "solid" ? subRaw.background : subRaw.background === "translucent" ? "translucent" : local.subtitle.background,
        defaultDelayMs: typeof subRaw.defaultDelayMs === "number" && !isNaN(subRaw.defaultDelayMs) ? subRaw.defaultDelayMs : local.subtitle.defaultDelayMs
      }
    };
  }
  function mergePreferences(base, patch) {
    return {
      region: patch.region || base.region,
      preferredLang: patch.preferredLang || base.preferredLang,
      subtitleLang: patch.subtitleLang !== void 0 ? patch.subtitleLang : base.subtitleLang,
      autoplayNext: typeof patch.autoplayNext === "boolean" ? patch.autoplayNext : base.autoplayNext,
      subtitle: {
        fontSize: patch.subtitle && (patch.subtitle.fontSize === "small" || patch.subtitle.fontSize === "large" || patch.subtitle.fontSize === "medium") ? patch.subtitle.fontSize : base.subtitle.fontSize,
        color: patch.subtitle && patch.subtitle.color ? patch.subtitle.color : base.subtitle.color,
        background: patch.subtitle && (patch.subtitle.background === "none" || patch.subtitle.background === "translucent" || patch.subtitle.background === "solid") ? patch.subtitle.background : base.subtitle.background,
        defaultDelayMs: patch.subtitle && typeof patch.subtitle.defaultDelayMs === "number" ? patch.subtitle.defaultDelayMs : base.subtitle.defaultDelayMs
      }
    };
  }
  function loadSearchHistory() {
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        const raw = window.localStorage.getItem(SEARCH_HISTORY_KEY);
        if (raw) {
          const arr = JSON.parse(raw);
          if (Array.isArray(arr)) {
            return arr.filter(x2 => typeof x2 === "string" && x2.trim().length > 0).slice(0, 8);
          }
        }
      }
    } catch (e3) {}
    return [];
  }
  function pushSearchHistory(query) {
    const clean = query.trim();
    if (!clean) return loadSearchHistory();
    const prev = loadSearchHistory().filter(q3 => q3.toLowerCase() !== clean.toLowerCase());
    const next = [clean].concat(prev).slice(0, 8);
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        window.localStorage.setItem(SEARCH_HISTORY_KEY, JSON.stringify(next));
      }
    } catch (e3) {}
    return next;
  }
  function clearSearchHistory() {
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        window.localStorage.removeItem(SEARCH_HISTORY_KEY);
      }
    } catch (e3) {}
  }
  function detectInitialServerUrl() {
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        const saved = window.localStorage.getItem(STORAGE_KEY);
        if (saved && saved.trim()) {
          return saved.trim().replace(/\/+$/, "");
        }
      }
    } catch (e3) {}
    if (typeof window !== "undefined" && window.location && window.location.protocol && window.location.protocol.indexOf("http") === 0 && window.location.hostname) {
      return window.location.origin.replace(/\/+$/, "");
    }
    return "http://192.168.1.100:" + DEFAULT_PORT;
  }
  function saveServerUrl(url) {
    const normalized = url.trim().replace(/\/+$/, "");
    try {
      if (typeof window !== "undefined" && window.localStorage) {
        window.localStorage.setItem(STORAGE_KEY, normalized);
      }
    } catch (e3) {}
    return normalized;
  }
  var ApiError = class extends Error {
    constructor(status, message, code, details) {
      super(message);
      this.status = status;
      this.code = code;
      this.details = details;
    }
  };
  var ApiClient = class {
    constructor(serverUrl, fetchImpl) {
      this.serverUrl = (serverUrl || detectInitialServerUrl()).replace(/\/+$/, "");
      this.fetchImpl = fetchImpl || (typeof fetch !== "undefined" ? typeof window !== "undefined" ? fetch.bind(window) : fetch : () => {
        throw new Error("fetch unavailable");
      });
    }
    getServerUrl() {
      return this.serverUrl;
    }
    setServerUrl(url) {
      this.serverUrl = url.trim().replace(/\/+$/, "");
    }
    resolveUrl(pathOrUrl) {
      if (!pathOrUrl) return "";
      if (/^https?:\/\//i.test(pathOrUrl)) return pathOrUrl;
      const path = pathOrUrl.charAt(0) === "/" ? pathOrUrl : "/" + pathOrUrl;
      return this.serverUrl + path;
    }
    artworkUrl(artworkUrl, artworkToken, width = 300) {
      if (artworkUrl) {
        return this.resolveUrl(artworkUrl);
      }
      if (artworkToken) {
        return this.resolveUrl("/api/v2/artwork/" + encodeURIComponent(artworkToken) + "?w=" + width);
      }
      return "";
    }
    async request(path, init) {
      const url = this.resolveUrl(path);
      const res = await this.fetchImpl(url, init);
      if (!res.ok) {
        let message = "HTTP " + res.status;
        let code = null;
        let details = void 0;
        try {
          const text = await res.text();
          if (text) {
            try {
              const parsed = JSON.parse(text);
              if (parsed && typeof parsed.error === "string") {
                message = parsed.error;
                code = parsed.code;
                if (Array.isArray(parsed.details)) {
                  details = parsed.details;
                }
              } else if (parsed && parsed.error && typeof parsed.error === "object") {
                const errObj = parsed.error;
                message = errObj.message || message;
                code = errObj.code || parsed.code || null;
                if (Array.isArray(errObj.details)) {
                  details = errObj.details;
                } else if (Array.isArray(parsed.details)) {
                  details = parsed.details;
                }
              } else {
                message = text;
              }
            } catch (jsonErr) {
              message = text;
            }
          }
        } catch (readErr) {}
        throw new ApiError(res.status, message, code, details);
      }
      return await res.json();
    }
    getHealth() {
      return this.request("/api/v2/health");
    }
    getProfiles() {
      return this.request("/api/v2/profiles");
    }
    getHome(profileId = "default") {
      return this.request("/api/v2/home?profileId=" + encodeURIComponent(profileId));
    }
    async getHomeV4(profileId = "default", region = "IN") {
      const env = await this.request("/api/v4/home?profileId=" + encodeURIComponent(profileId) + "&region=" + encodeURIComponent(region));
      if (!env.data) throw new ApiError(500, env.error ? env.error.message : "Empty v4 home response");
      const nonEmptySections = (env.data.sections || []).map(s3 => ({
        id: s3.id,
        title: s3.title,
        kind: s3.kind,
        items: (s3.items || []).map(mapV4ItemToCard)
      })).filter(s3 => s3.items.length > 0);
      return {
        profileId: env.data.profileId,
        region: env.data.region,
        hero: env.data.hero ? mapV4ItemToCard(env.data.hero) : null,
        sections: nonEmptySections,
        partialResults: Boolean(env.data.partialResults),
        providerWarnings: env.data.providerWarnings || []
      };
    }
    search(query, page = 1) {
      return this.request("/api/v2/search?q=" + encodeURIComponent(query) + "&page=" + page);
    }
    async searchV4(query, type = "", page = 1, region = "IN") {
      let url = "/api/v4/search?q=" + encodeURIComponent(query) + "&page=" + page + "&region=" + encodeURIComponent(region) + "&includeMetadata=true";
      if (type) url += "&type=" + encodeURIComponent(type);
      const env = await this.request(url);
      return {
        query,
        items: (env.data || []).map(mapV4ItemToCard),
        page: env.meta ? env.meta.page : page,
        hasMore: env.meta ? Boolean(env.meta.hasMore) : false
      };
    }
    async browseV4(params) {
      const page = params.page && params.page > 0 ? params.page : 1;
      let url = "/api/v4/browse?page=" + page + "&region=" + encodeURIComponent(params.region || "IN");
      if (params.type) url += "&type=" + encodeURIComponent(params.type);
      if (params.genre) url += "&genre=" + encodeURIComponent(params.genre);
      if (params.year) url += "&year=" + encodeURIComponent(params.year);
      if (params.providerId) url += "&providerId=" + encodeURIComponent(params.providerId);
      const env = await this.request(url);
      return {
        items: (env.data || []).map(mapV4ItemToCard),
        page: env.meta ? env.meta.page : page,
        pageSize: env.meta ? env.meta.pageSize : 20,
        hasMore: env.meta ? Boolean(env.meta.hasMore) : false
      };
    }
    async getLibraryV4(params) {
      const queryParts = [];
      if (params && params.providerId) queryParts.push("providerId=" + encodeURIComponent(params.providerId));
      if (params && params.type) queryParts.push("type=" + encodeURIComponent(params.type));
      if (params && params.unwatchedOnly) queryParts.push("unwatchedOnly=true");
      const url = "/api/v4/library" + (queryParts.length > 0 ? "?" + queryParts.join("&") : "");
      const env = await this.request(url);
      if (!env.data) {
        return {
          collections: [],
          items: []
        };
      }
      return {
        collections: env.data.collections || env.data.libraries || [],
        items: (env.data.items || []).map(mapV4ItemToCard)
      };
    }
    async syncLibraryV4(providerId) {
      const url = "/api/v4/library/sync" + (providerId ? "?providerId=" + encodeURIComponent(providerId) : "");
      const env = await this.request(url, {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify({})
      });
      return env.data || {
        syncedCount: 0,
        mappedCount: 0,
        durationMs: 0
      };
    }
    getTitleDetails(id, profileId = "default") {
      return this.request("/api/v2/title/" + encodeURIComponent(id) + "?profileId=" + encodeURIComponent(profileId));
    }
    async getTitleDetailsV4(id, profileId = "default", region = "IN") {
      const env = await this.request("/api/v4/titles/" + encodeURIComponent(id) + "?profileId=" + encodeURIComponent(profileId) + "&region=" + encodeURIComponent(region));
      if (!env.data) throw new ApiError(404, env.error ? env.error.message : "Title not found");
      const d3 = env.data;
      const sources = (d3.sources || []).map(s3 => ({
        providerId: s3.providerId,
        providerName: s3.providerName,
        providerItemId: s3.providerItemId,
        assetType: s3.assetType || "FEATURE_FILM",
        authorizationMode: s3.authorizationMode,
        label: s3.label || s3.providerName,
        qualityLabel: s3.qualityLabel || null,
        container: s3.container || null,
        videoCodec: s3.videoCodec || null,
        audioCodec: s3.audioCodec || null,
        width: s3.width || null,
        height: s3.height || null,
        bitrateBps: s3.bitrateBps || null,
        compatible: s3.compatible !== false,
        reason: s3.reason || null
      }));
      const firstSource = sources.length > 0 ? sources[0] : null;
      return {
        id: d3.canonicalId,
        canonicalId: d3.canonicalId,
        providerId: firstSource ? firstSource.providerId : "tmdb",
        mediaId: firstSource ? firstSource.providerItemId : d3.canonicalId,
        title: d3.title,
        mediaType: d3.mediaType,
        year: d3.year,
        plot: d3.overview,
        tags: d3.genres || [],
        genres: d3.genres || [],
        durationMs: d3.runtimeMs,
        posterArtworkUrl: d3.posterArtworkUrl,
        backdropArtworkUrl: d3.backdropArtworkUrl,
        inWatchlist: d3.inWatchlist,
        resumePositionMs: d3.resumePositionMs || 0,
        resumeEpisodeId: d3.resumeEpisodeId,
        primaryAction: d3.primaryAction,
        availabilityState: d3.availabilityState,
        voteAverage: d3.voteAverage,
        cast: d3.cast || [],
        trailers: d3.trailers || [],
        offers: d3.offers || [],
        similar: (d3.similar || []).map(mapV4ItemToCard),
        seasonNumbers: d3.seasonNumbers || [],
        nextUpEpisode: d3.nextUpEpisode ? {
          id: d3.nextUpEpisode.id,
          mediaId: d3.nextUpEpisode.providerItemId || d3.nextUpEpisode.id,
          title: d3.nextUpEpisode.name,
          season: d3.nextUpEpisode.seasonNumber,
          episode: d3.nextUpEpisode.episodeNumber,
          durationMs: d3.nextUpEpisode.durationMs,
          posterArtworkUrl: d3.nextUpEpisode.stillArtworkUrl,
          resumePositionMs: d3.nextUpEpisode.resumePositionMs || 0,
          completed: Boolean(d3.nextUpEpisode.completed),
          overview: d3.nextUpEpisode.overview || null
        } : null,
        collectionId: d3.collectionId || null,
        collectionName: d3.collectionName || null,
        attribution: d3.attribution,
        episodes: (d3.episodes || []).map(ep => ({
          id: ep.id,
          mediaId: ep.providerItemId || ep.id,
          title: ep.name,
          season: ep.seasonNumber,
          episode: ep.episodeNumber,
          durationMs: ep.durationMs,
          posterArtworkUrl: ep.stillArtworkUrl,
          resumePositionMs: ep.resumePositionMs || 0,
          completed: Boolean(ep.completed),
          overview: ep.overview || null
        })),
        providers: sources.map(s3 => ({
          id: s3.providerId,
          name: s3.providerName,
          kind: s3.authorizationMode
        })),
        sources
      };
    }
    async getTitleSeasonV4(canonicalId, seasonNumber, profileId = "default", region = "IN") {
      const env = await this.request("/api/v4/titles/" + encodeURIComponent(canonicalId) + "/seasons/" + encodeURIComponent(String(seasonNumber)) + "?profileId=" + encodeURIComponent(profileId) + "&region=" + encodeURIComponent(region));
      const eps = env.data && env.data.episodes ? env.data.episodes : [];
      return eps.map(ep => ({
        id: ep.id,
        mediaId: ep.providerItemId || ep.id,
        title: ep.name,
        season: ep.seasonNumber,
        episode: ep.episodeNumber,
        durationMs: ep.durationMs,
        posterArtworkUrl: ep.stillArtworkUrl,
        resumePositionMs: ep.resumePositionMs || 0,
        completed: Boolean(ep.completed),
        overview: ep.overview || null
      }));
    }
    async searchPeopleV4(query) {
      const env = await this.request("/api/v4/people/search?q=" + encodeURIComponent(query));
      return env.data || [];
    }
    async getPersonDetailsV4(personId) {
      const env = await this.request("/api/v4/people/" + encodeURIComponent(String(personId)));
      if (!env.data) return null;
      return {
        personId: env.data.personId,
        name: env.data.name,
        knownForDepartment: env.data.knownForDepartment || null,
        biography: env.data.biography || null,
        birthday: env.data.birthday || null,
        placeOfBirth: env.data.placeOfBirth || null,
        profileArtworkUrl: env.data.profileArtworkUrl || null,
        credits: (env.data.credits || []).map(mapV4ItemToCard)
      };
    }
    async getCollectionDetailsV4(collectionId) {
      const env = await this.request("/api/v4/collections/" + encodeURIComponent(String(collectionId)));
      if (!env.data) return null;
      return {
        collectionId: env.data.collectionId,
        name: env.data.name,
        overview: env.data.overview || null,
        posterArtworkUrl: env.data.posterArtworkUrl || null,
        backdropArtworkUrl: env.data.backdropArtworkUrl || null,
        parts: (env.data.parts || []).map(mapV4ItemToCard)
      };
    }
    async getLiveChannelsV4(group) {
      const url = "/api/v4/live/channels" + (group ? "?group=" + encodeURIComponent(group) : "");
      const env = await this.request(url);
      return env.data || {
        groups: [],
        channels: []
      };
    }
    async getTitleSourcesV4(canonicalId) {
      const env = await this.request("/api/v4/titles/" + encodeURIComponent(canonicalId) + "/sources");
      return (env.data || []).map(s3 => ({
        providerId: s3.providerId,
        providerName: s3.providerName,
        providerItemId: s3.providerItemId,
        assetType: s3.assetType || "FEATURE_FILM",
        authorizationMode: s3.authorizationMode,
        label: s3.label || s3.providerName,
        qualityLabel: s3.qualityLabel || null,
        container: s3.container || null,
        videoCodec: s3.videoCodec || null,
        audioCodec: s3.audioCodec || null,
        width: s3.width || null,
        height: s3.height || null,
        bitrateBps: s3.bitrateBps || null,
        compatible: s3.compatible !== false,
        reason: s3.reason || null
      }));
    }
    resolvePlayback(req) {
      return this.request("/api/v2/playback/resolve", {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify(req)
      });
    }
    closePlayback(sessionToken) {
      return this.request("/api/v2/playback/close", {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify({
          sessionToken
        })
      });
    }
    fetchSubtitles(cueUrl) {
      return this.request(cueUrl);
    }
    reportProgress(req) {
      return this.request("/api/v2/history/progress", {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify(req)
      });
    }
    async markWatchedV4(req) {
      const env = await this.request("/api/v4/history/watched", {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify(req)
      });
      return {
        saved: env.data ? Boolean(env.data.saved !== false) : true
      };
    }
    async updateProfilePreferencesV4(profileId, req) {
      const env = await this.request("/api/v4/profiles/" + encodeURIComponent(profileId) + "/preferences", {
        method: "PUT",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify(req)
      });
      if (env.data) return env.data;
      return {
        id: profileId,
        name: profileId,
        isKids: false,
        preferredLang: req.preferredLang,
        subtitleLang: req.subtitleLang,
        subtitleStyle: req.subtitleStyle
      };
    }
    getWatchlist(profileId = "default") {
      return this.request("/api/v2/watchlist?profileId=" + encodeURIComponent(profileId));
    }
    addToWatchlist(req) {
      return this.request("/api/v2/watchlist", {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify(req)
      });
    }
    removeFromWatchlist(canonicalId, profileId = "default") {
      return this.request("/api/v2/watchlist?profileId=" + encodeURIComponent(profileId) + "&canonicalId=" + encodeURIComponent(canonicalId), {
        method: "DELETE"
      });
    }
    sendTelemetry(req) {
      return this.request("/api/v2/telemetry/log", {
        method: "POST",
        headers: {
          "Content-Type": "application/json"
        },
        body: JSON.stringify(req)
      }).catch(() => ({
        stored: false
      }));
    }
  };
  function mapV4ItemToCard(raw) {
    const firstBadge = raw.providerBadges && raw.providerBadges.length > 0 ? raw.providerBadges[0] : null;
    const primaryState = raw.availabilitySummary ? raw.availabilitySummary.primaryState : void 0;
    const isUnavailable = raw.playbackSummary === "UNAVAILABLE" || primaryState === "UNSUPPORTED_ON_DEVICE" || primaryState === "NO_CONFIRMED_OFFER";
    return {
      id: raw.canonicalId,
      canonicalId: raw.canonicalId,
      providerId: firstBadge ? firstBadge.id : "tmdb",
      mediaId: raw.canonicalId,
      title: raw.title,
      mediaType: raw.mediaType,
      year: raw.year,
      posterArtworkUrl: raw.posterArtworkUrl,
      backdropArtworkUrl: raw.backdropArtworkUrl,
      resumePositionMs: raw.resumePositionMs,
      durationMs: raw.durationMs,
      playbackSummary: raw.playbackSummary,
      providerNames: (raw.providerBadges || []).map(b2 => b2.name),
      genres: raw.genres || [],
      unavailable: isUnavailable
    };
  }

  // src/navigation/spatialNav.ts
  function registerTizenKeys() {
    try {
      if (typeof window !== "undefined") {
        const w3 = window;
        if (w3.tizen && w3.tizen.tvinputdevice && typeof w3.tizen.tvinputdevice.registerKeyBatch === "function") {
          w3.tizen.tvinputdevice.registerKeyBatch(["MediaPlayPause", "MediaPlay", "MediaPause", "MediaStop", "MediaFastForward", "MediaRewind", "ColorF0Red", "ColorF1Green", "ColorF2Yellow", "ColorF3Blue"]);
        }
      }
    } catch (e3) {}
  }
  function exitTizenApp() {
    try {
      if (typeof window !== "undefined") {
        const w3 = window;
        if (w3.tizen && w3.tizen.application && typeof w3.tizen.application.getCurrentApplication === "function") {
          const app = w3.tizen.application.getCurrentApplication();
          if (app && typeof app.exit === "function") {
            app.exit();
          }
        }
      }
    } catch (e3) {}
  }
  function getActiveFocusScope(options) {
    if (typeof document === "undefined") return null;
    if (options.playerOpen) {
      if (options.playerDrawerOpen) {
        const drawer = document.getElementById("player-drawer");
        if (drawer && drawer.className.indexOf("hidden") === -1) return drawer;
      }
      return document.getElementById("player-overlay") || document;
    }
    if (options.sourcePickerOpen) {
      return document.getElementById("source-picker-modal") || document;
    }
    if (options.externalModalOpen) {
      return document.getElementById("external-modal") || document;
    }
    return document.getElementById("app") || document;
  }
  function hasHiddenClass(el) {
    const cls = typeof el.className === "string" ? el.className : typeof el.getAttribute === "function" ? el.getAttribute("class") || "" : "";
    return Boolean(cls && /\bhidden\b/.test(cls));
  }
  function isElementOrAncestorHidden(el) {
    let cur = el;
    while (cur) {
      if (cur.nodeType === 1) {
        if (hasHiddenClass(cur)) {
          return true;
        }
        if (typeof document !== "undefined" && cur === document.body) {
          break;
        }
      }
      cur = cur.parentNode;
    }
    return false;
  }
  function getVisibleFocusables(scopeRoot) {
    const scope = scopeRoot || (typeof document !== "undefined" ? document : null);
    if (!scope) return [];
    const all = scope.querySelectorAll(".focusable");
    const visible = [];
    for (let i3 = 0; i3 < all.length; i3++) {
      const el = all[i3];
      if (el.disabled) continue;
      if (isElementOrAncestorHidden(el)) continue;
      if (el.offsetParent !== null || typeof window !== "undefined" && el.__testVisible) {
        visible.push(el);
      }
    }
    return visible;
  }
  function focusFirstInScope(scopeRoot) {
    const list = getVisibleFocusables(scopeRoot);
    if (list.length === 0) return null;
    list[0].focus();
    return list[0];
  }
  function moveSpatialFocus(direction, scopeRoot) {
    const list = getVisibleFocusables(scopeRoot);
    if (list.length === 0) return null;
    const current = document.activeElement;
    if (!current || list.indexOf(current) === -1) {
      list[0].focus();
      return list[0];
    }
    const rect = current.getBoundingClientRect();
    const cx = rect.left + rect.width / 2;
    const cy = rect.top + rect.height / 2;
    let best = null;
    let bestScore = Infinity;
    for (let i3 = 0; i3 < list.length; i3++) {
      const cand = list[i3];
      if (cand === current) continue;
      const r3 = cand.getBoundingClientRect();
      if (r3.width === 0 && r3.height === 0) continue;
      const x2 = r3.left + r3.width / 2;
      const y3 = r3.top + r3.height / 2;
      const dx = x2 - cx;
      const dy = y3 - cy;
      let valid = false;
      let primary = 0;
      let secondary = 0;
      if (direction === "right" && dx > 5) {
        valid = true;
        primary = dx;
        secondary = Math.abs(dy);
      } else if (direction === "left" && dx < -5) {
        valid = true;
        primary = -dx;
        secondary = Math.abs(dy);
      } else if (direction === "down" && dy > 5) {
        valid = true;
        primary = dy;
        secondary = Math.abs(dx);
      } else if (direction === "up" && dy < -5) {
        valid = true;
        primary = -dy;
        secondary = Math.abs(dx);
      }
      if (valid) {
        const score = primary + secondary * 2.5;
        if (score < bestScore) {
          bestScore = score;
          best = cand;
        }
      }
    }
    if (best) {
      best.focus();
      if (typeof best.scrollIntoView === "function") {
        try {
          best.scrollIntoView({
            block: "nearest",
            inline: "nearest"
          });
        } catch (e3) {
          best.scrollIntoView();
        }
      }
    }
    return best;
  }

  // src/player/AudioTrackManager.ts
  var UNSUPPORTED_AUDIO_PATTERNS = ["dts", "dca", "dtshd", "dts-hd", "truehd"];
  function isAudioCodecSupported(codec) {
    if (!codec) return true;
    const normalized = codec.trim().toLowerCase();
    for (let i3 = 0; i3 < UNSUPPORTED_AUDIO_PATTERNS.length; i3++) {
      if (normalized.indexOf(UNSUPPORTED_AUDIO_PATTERNS[i3]) !== -1) {
        return false;
      }
    }
    return true;
  }
  var AudioTrackManager = class {
    constructor() {
      this.tracks = [];
      this.activeTrackIndex = null;
    }
    loadFromBackend(backendTracks) {
      this.tracks = (backendTracks || []).map((t3, idx) => {
        const parsedIndex = /^\d+$/.test(String(t3.trackId || "")) ? parseInt(String(t3.trackId), 10) : idx;
        return {
          index: parsedIndex,
          trackId: t3.trackId,
          lang: t3.lang || "und",
          label: t3.label || t3.lang || "Track " + (idx + 1),
          codec: t3.codec || null,
          supported: t3.supported !== false && isAudioCodecSupported(t3.codec)
        };
      });
      const firstSupported = this.getSupportedTracks()[0];
      this.activeTrackIndex = firstSupported ? firstSupported.index : null;
      return this.getSupportedTracks();
    }
    loadFromAdapter(adapterTracks) {
      const audioOnly = (adapterTracks || []).filter(t3 => String(t3.type || "").toUpperCase() === "AUDIO");
      this.tracks = audioOnly.map(t3 => {
        const codec = t3.codec || (t3.extraInfo && typeof t3.extraInfo.codec === "string" ? t3.extraInfo.codec : null);
        return {
          index: t3.index,
          trackId: String(t3.index),
          lang: t3.lang || "und",
          label: t3.label || t3.lang || "Audio " + t3.index,
          codec,
          supported: isAudioCodecSupported(codec)
        };
      });
      const firstSupported = this.getSupportedTracks()[0];
      this.activeTrackIndex = firstSupported ? firstSupported.index : null;
      return this.getSupportedTracks();
    }
    mergeAdapterTracks(adapterTracks) {
      const audioOnly = (adapterTracks || []).filter(t3 => String(t3.type || "").toUpperCase() === "AUDIO");
      if (audioOnly.length === 0) {
        return this.getSupportedTracks();
      }
      if (this.tracks.length === 0) {
        return this.loadFromAdapter(audioOnly);
      }
      const usedAdapterIndices = {};
      this.tracks = this.tracks.map((track, idx) => {
        let matched = audioOnly.find(a3 => !usedAdapterIndices[a3.index] && a3.index === track.index);
        if (!matched && track.lang && track.lang !== "und") {
          const trackLang = track.lang.toLowerCase();
          matched = audioOnly.find(a3 => !usedAdapterIndices[a3.index] && (a3.lang || "").toLowerCase() === trackLang);
        }
        if (!matched && idx < audioOnly.length && !usedAdapterIndices[audioOnly[idx].index]) {
          matched = audioOnly[idx];
        }
        if (!matched) {
          return track;
        }
        usedAdapterIndices[matched.index] = true;
        const nativeCodec = matched.codec || (matched.extraInfo && typeof matched.extraInfo.codec === "string" ? matched.extraInfo.codec : track.codec);
        const isSupported = track.supported && isAudioCodecSupported(nativeCodec);
        return {
          ...track,
          index: matched.index,
          codec: nativeCodec || null,
          supported: isSupported
        };
      });
      const activeStillSupported = this.tracks.find(t3 => t3.index === this.activeTrackIndex && t3.supported);
      if (!activeStillSupported) {
        const firstSupported = this.getSupportedTracks()[0];
        this.activeTrackIndex = firstSupported ? firstSupported.index : null;
      }
      return this.getSupportedTracks();
    }
    getAllTracks() {
      return this.tracks.slice();
    }
    getSupportedTracks() {
      return this.tracks.filter(t3 => t3.supported);
    }
    getActiveTrackIndex() {
      return this.activeTrackIndex;
    }
    async selectAudioTrack(trackIndex, adapter) {
      const match = this.tracks.find(t3 => t3.index === trackIndex);
      if (!match || !match.supported) {
        return false;
      }
      const result = await adapter.selectAudioTrack(match.index);
      if (result === false) {
        return false;
      }
      this.activeTrackIndex = match.index;
      return true;
    }
    clear() {
      this.tracks = [];
      this.activeTrackIndex = null;
    }
  };

  // src/player/AVPlayAdapter.ts
  function getGlobalAvPlay() {
    if (typeof window === "undefined") return null;
    const w3 = window;
    return w3.webapis && w3.webapis.avplay ? w3.webapis.avplay : null;
  }
  var AVPlayAdapter = class {
    constructor(getAvPlay) {
      this.name = "AVPlayAdapter";
      this.callbacks = {};
      this.currentTimeMs = 0;
      this.durationMs = 0;
      this.displayRect = {
        x: 0,
        y: 0,
        w: 1920,
        h: 1080
      };
      this.getAvPlay = getAvPlay || (() => {
        const av = getGlobalAvPlay();
        if (!av) {
          throw new Error("window.webapis.avplay is not available");
        }
        return av;
      });
    }
    setCallbacks(callbacks) {
      this.callbacks = callbacks || {};
    }
    setDisplayRect(x2, y3, w3, h3) {
      this.displayRect = {
        x: x2,
        y: y3,
        w: w3,
        h: h3
      };
      try {
        this.getAvPlay().setDisplayRect(x2, y3, w3, h3);
      } catch (e3) {}
    }
    open(url) {
      const avplay = this.getAvPlay();
      this.currentTimeMs = 0;
      this.durationMs = 0;
      avplay.open(url);
      const w3 = typeof window !== "undefined" ? window.innerWidth || this.displayRect.w : this.displayRect.w;
      const h3 = typeof window !== "undefined" ? window.innerHeight || this.displayRect.h : this.displayRect.h;
      avplay.setDisplayRect(0, 0, w3, h3);
      avplay.setDisplayMethod("PLAYER_DISPLAY_MODE_LETTER_BOX");
      avplay.setListener({
        onbufferingstart: () => {
          if (this.callbacks.onBufferingStart) this.callbacks.onBufferingStart();
        },
        onbufferingcomplete: () => {
          if (this.callbacks.onBufferingComplete) this.callbacks.onBufferingComplete();
        },
        oncurrentplaytime: ms => {
          this.currentTimeMs = ms || 0;
          try {
            this.durationMs = avplay.getDuration() || this.durationMs;
          } catch (e3) {}
          if (this.callbacks.onCurrentPlayTime) {
            this.callbacks.onCurrentPlayTime(this.currentTimeMs);
          }
        },
        onstreamcompleted: () => {
          if (this.callbacks.onStreamCompleted) this.callbacks.onStreamCompleted();
        },
        onerror: err => {
          if (this.callbacks.onError) {
            this.callbacks.onError(typeof err === "string" ? err : String(err || "AVPlay error"));
          }
        },
        onsubtitlechange: (duration, text) => {
          if (this.callbacks.onSubtitleChange) {
            this.callbacks.onSubtitleChange(Number(duration) || 0, String(text || ""));
          }
        }
      });
    }
    prepareAsync() {
      const avplay = this.getAvPlay();
      return new Promise((resolve, reject) => {
        try {
          avplay.prepareAsync(() => {
            try {
              this.durationMs = avplay.getDuration() || 0;
            } catch (e3) {
              this.durationMs = 0;
            }
            resolve();
          }, err => {
            reject(new Error(typeof err === "string" ? err : "AVPlay prepareAsync failed"));
          });
        } catch (e3) {
          reject(e3);
        }
      });
    }
    play() {
      this.getAvPlay().play();
    }
    pause() {
      this.getAvPlay().pause();
    }
    stop() {
      try {
        this.getAvPlay().stop();
      } catch (e3) {}
    }
    close() {
      try {
        this.getAvPlay().close();
      } catch (e3) {}
      this.currentTimeMs = 0;
      this.durationMs = 0;
    }
    suspend() {
      this.getAvPlay().suspend();
    }
    restore() {
      this.getAvPlay().restore();
    }
    jumpForward(ms) {
      this.getAvPlay().jumpForward(Math.max(0, Math.round(ms)));
    }
    jumpBackward(ms) {
      this.getAvPlay().jumpBackward(Math.max(0, Math.round(ms)));
    }
    seekTo(ms) {
      const avplay = this.getAvPlay();
      const target = Math.max(0, Math.round(ms));
      if (typeof avplay.seekTo === "function") {
        avplay.seekTo(target);
        return;
      }
      const delta = target - this.getCurrentTime();
      if (delta > 0) {
        avplay.jumpForward(delta);
      } else if (delta < 0) {
        avplay.jumpBackward(Math.abs(delta));
      }
    }
    getDuration() {
      try {
        const d3 = this.getAvPlay().getDuration();
        if (d3 > 0) this.durationMs = d3;
      } catch (e3) {}
      return this.durationMs;
    }
    getCurrentTime() {
      try {
        const t3 = this.getAvPlay().getCurrentTime();
        if (typeof t3 === "number" && !isNaN(t3)) {
          this.currentTimeMs = t3;
        }
      } catch (e3) {}
      return this.currentTimeMs;
    }
    getTracks() {
      try {
        const avplay = this.getAvPlay();
        if (typeof avplay.getTotalTrackInfo !== "function") {
          return [];
        }
        const raw = avplay.getTotalTrackInfo() || [];
        return raw.map(item => {
          let parsed = {};
          if (item.extra_info) {
            try {
              parsed = JSON.parse(item.extra_info);
            } catch (e3) {
              parsed = {};
            }
          }
          const lang = typeof parsed.language === "string" ? parsed.language : "und";
          const codec = typeof parsed.codec === "string" ? parsed.codec : void 0;
          return {
            index: item.index,
            type: item.type,
            lang,
            label: lang + (codec ? " (" + codec + ")" : ""),
            codec,
            extraInfo: parsed
          };
        });
      } catch (e3) {
        return [];
      }
    }
    selectAudioTrack(trackIndex) {
      try {
        const avplay = this.getAvPlay();
        if (typeof avplay.setSelectTrack !== "function") {
          return false;
        }
        avplay.setSelectTrack("AUDIO", trackIndex);
        return true;
      } catch (e3) {
        return false;
      }
    }
  };

  // src/player/HTML5Adapter.ts
  var HTML5Adapter = class {
    constructor(getVideoElement) {
      this.name = "HTML5Adapter";
      this.callbacks = {};
      this.wasPlayingBeforeSuspend = false;
      this.preparedUrl = "";
      this.getVideoElement = getVideoElement;
    }
    setCallbacks(callbacks) {
      this.callbacks = callbacks || {};
    }
    setDisplayRect(_x, _y, _w, _h) {}
    open(url) {
      const video = this.getVideoElement();
      this.preparedUrl = url;
      this.wasPlayingBeforeSuspend = false;
      video.ontimeupdate = () => {
        if (this.callbacks.onCurrentPlayTime) {
          this.callbacks.onCurrentPlayTime(Math.floor((video.currentTime || 0) * 1e3));
        }
      };
      video.onwaiting = () => {
        if (this.callbacks.onBufferingStart) this.callbacks.onBufferingStart();
      };
      video.onplaying = () => {
        if (this.callbacks.onBufferingComplete) this.callbacks.onBufferingComplete();
      };
      video.onended = () => {
        if (this.callbacks.onStreamCompleted) this.callbacks.onStreamCompleted();
      };
      video.onerror = () => {
        if (this.callbacks.onError) {
          const mediaErr = video.error;
          const msg = mediaErr && mediaErr.message ? mediaErr.message : "HTML5 video error";
          this.callbacks.onError(msg);
        }
      };
      video.src = url;
      video.load();
    }
    prepareAsync() {
      const video = this.getVideoElement();
      if (video.readyState >= 1) {
        return Promise.resolve();
      }
      return new Promise((resolve, reject) => {
        let settled = false;
        const cleanup = () => {
          video.removeEventListener("loadedmetadata", onReady);
          video.removeEventListener("canplay", onReady);
          video.removeEventListener("error", onErr);
        };
        const onReady = () => {
          if (settled) return;
          settled = true;
          cleanup();
          resolve();
        };
        const onErr = () => {
          if (settled) return;
          settled = true;
          cleanup();
          reject(new Error("Failed to load media metadata for " + this.preparedUrl));
        };
        video.addEventListener("loadedmetadata", onReady);
        video.addEventListener("canplay", onReady);
        video.addEventListener("error", onErr);
      });
    }
    async play() {
      const video = this.getVideoElement();
      await video.play();
    }
    pause() {
      const video = this.getVideoElement();
      video.pause();
    }
    stop() {
      const video = this.getVideoElement();
      video.pause();
    }
    close() {
      const video = this.getVideoElement();
      video.ontimeupdate = null;
      video.onwaiting = null;
      video.onplaying = null;
      video.onended = null;
      video.onerror = null;
      video.pause();
      video.removeAttribute("src");
      video.load();
      this.preparedUrl = "";
      this.wasPlayingBeforeSuspend = false;
    }
    suspend() {
      const video = this.getVideoElement();
      this.wasPlayingBeforeSuspend = !video.paused;
      video.pause();
    }
    async restore() {
      if (this.wasPlayingBeforeSuspend) {
        this.wasPlayingBeforeSuspend = false;
        await this.getVideoElement().play();
      }
    }
    jumpForward(ms) {
      const video = this.getVideoElement();
      const dur = isFinite(video.duration) ? video.duration : Infinity;
      video.currentTime = Math.min(dur, (video.currentTime || 0) + ms / 1e3);
    }
    jumpBackward(ms) {
      const video = this.getVideoElement();
      video.currentTime = Math.max(0, (video.currentTime || 0) - ms / 1e3);
    }
    seekTo(ms) {
      const video = this.getVideoElement();
      video.currentTime = Math.max(0, ms / 1e3);
    }
    getDuration() {
      const video = this.getVideoElement();
      return isFinite(video.duration) ? Math.floor(video.duration * 1e3) : 0;
    }
    getCurrentTime() {
      const video = this.getVideoElement();
      return Math.floor((video.currentTime || 0) * 1e3);
    }
    getTracks() {
      return [];
    }
    selectAudioTrack(_trackIndex) {
      return false;
    }
  };

  // src/player/LifecycleManager.ts
  var LifecycleManager = class {
    constructor(options) {
      this.screenSaverEnabled = true;
      this.pendingSuspend = false;
      this.stateManager = options.stateManager;
      this.onSuspend = options.suspend;
      this.onRestore = options.restore;
      this.onResumeReady = options.onResumeReady;
      this.doc = options.doc !== void 0 ? options.doc : typeof document !== "undefined" ? document : void 0;
      this.getAppCommon = options.getAppCommon || (() => {
        if (typeof window !== "undefined") {
          const w3 = window;
          return w3.webapis && w3.webapis.appcommon ? w3.webapis.appcommon : void 0;
        }
        return void 0;
      });
      this.boundVisibilityHandler = () => {
        this.handleVisibilityChange();
      };
      if (this.doc && typeof this.doc.addEventListener === "function") {
        this.doc.addEventListener("visibilitychange", this.boundVisibilityHandler);
      }
      this.unsubscribeState = this.stateManager.onStateChange(nextState => {
        if (nextState === "PLAYING") {
          this.setScreenSaver(false);
        } else {
          if (nextState === "NONE") {
            this.pendingSuspend = false;
          }
          this.setScreenSaver(true);
        }
      });
    }
    isScreenSaverEnabled() {
      return this.screenSaverEnabled;
    }
    isHidden() {
      return this.doc ? Boolean(this.doc.hidden || this.doc.visibilityState === "hidden") : false;
    }
    hasPendingSuspend() {
      return this.pendingSuspend;
    }
    clearPendingSuspend() {
      this.pendingSuspend = false;
    }
    setScreenSaver(enable) {
      this.screenSaverEnabled = enable;
      try {
        const appCommon = this.getAppCommon();
        if (!appCommon || typeof appCommon.setScreenSaver !== "function") {
          return;
        }
        const states = appCommon.AppCommonScreenSaverState || {};
        const offVal = typeof states.SCREEN_SAVER_OFF === "number" ? states.SCREEN_SAVER_OFF : 0;
        const onVal = typeof states.SCREEN_SAVER_ON === "number" ? states.SCREEN_SAVER_ON : 1;
        appCommon.setScreenSaver(enable ? onVal : offVal);
      } catch (e3) {}
    }
    handleVisibilityChange() {
      const hidden = this.isHidden();
      const currentState = this.stateManager.getState();
      if (hidden) {
        this.setScreenSaver(true);
        if (currentState === "PLAYING" || currentState === "PAUSED") {
          this.pendingSuspend = false;
          return this.onSuspend().catch(() => void 0);
        }
        if (currentState === "IDLE" || currentState === "PREPARING" || currentState === "READY") {
          this.pendingSuspend = true;
        }
        return Promise.resolve();
      }
      const wasPending = this.pendingSuspend;
      this.pendingSuspend = false;
      if (currentState === "SUSPENDED_PLAYING" || currentState === "SUSPENDED_PAUSED") {
        return this.onRestore().catch(() => void 0);
      }
      if (wasPending && currentState === "READY" && this.onResumeReady) {
        return this.onResumeReady().catch(() => void 0);
      }
      return Promise.resolve();
    }
    dispose() {
      if (this.doc && typeof this.doc.removeEventListener === "function") {
        this.doc.removeEventListener("visibilitychange", this.boundVisibilityHandler);
      }
      if (this.unsubscribeState) {
        this.unsubscribeState();
        this.unsubscribeState = void 0;
      }
      this.pendingSuspend = false;
      this.setScreenSaver(true);
    }
  };

  // src/player/PlaybackQueue.ts
  var PlaybackQueue = class {
    constructor() {
      this.episodes = [];
      this.currentEpisodeIndex = -1;
      this.sources = [];
      this.failedSourceIds = {};
    }
    setEpisodes(episodes, currentEpisodeId) {
      this.episodes = (episodes || []).slice();
      if (currentEpisodeId) {
        this.currentEpisodeIndex = this.episodes.findIndex(ep => ep.id === currentEpisodeId || ep.mediaId === currentEpisodeId);
      } else {
        this.currentEpisodeIndex = -1;
      }
    }
    getCurrentEpisode() {
      if (this.currentEpisodeIndex < 0 || this.currentEpisodeIndex >= this.episodes.length) {
        return null;
      }
      return this.episodes[this.currentEpisodeIndex];
    }
    getNextEpisode() {
      const nextIdx = this.currentEpisodeIndex + 1;
      if (this.currentEpisodeIndex < 0 || nextIdx >= this.episodes.length) {
        return null;
      }
      return this.episodes[nextIdx];
    }
    advanceToNextEpisode() {
      const next = this.getNextEpisode();
      if (next) {
        this.currentEpisodeIndex += 1;
      }
      return next;
    }
    setSources(selected, alternatives) {
      this.sources = [selected].concat(alternatives || []);
      this.failedSourceIds = {};
    }
    markSourceFailed(sourceId) {
      this.failedSourceIds[sourceId] = true;
    }
    getNextAvailableSource() {
      for (let i3 = 0; i3 < this.sources.length; i3++) {
        const s3 = this.sources[i3];
        if (!this.failedSourceIds[s3.sourceId]) {
          return s3;
        }
      }
      return null;
    }
    clear() {
      this.episodes = [];
      this.currentEpisodeIndex = -1;
      this.sources = [];
      this.failedSourceIds = {};
    }
  };

  // src/player/PlayerStateManager.ts
  var VALID_TRANSITIONS = {
    NONE: ["IDLE"],
    IDLE: ["PREPARING", "NONE"],
    PREPARING: ["READY", "NONE"],
    READY: ["PLAYING", "NONE"],
    PLAYING: ["PAUSED", "SUSPENDED_PLAYING", "NONE"],
    PAUSED: ["PLAYING", "SUSPENDED_PAUSED", "NONE"],
    SUSPENDED_PLAYING: ["PLAYING", "NONE"],
    SUSPENDED_PAUSED: ["PAUSED", "NONE"]
  };
  var PlayerStateManager = class {
    constructor() {
      this.state = "NONE";
      this.listeners = [];
      this.queueTail = Promise.resolve();
    }
    getState() {
      return this.state;
    }
    canTransition(from, to) {
      const allowed = VALID_TRANSITIONS[from];
      return allowed ? allowed.indexOf(to) !== -1 : false;
    }
    transition(nextState) {
      if (this.state === nextState) {
        return this.state;
      }
      if (!this.canTransition(this.state, nextState)) {
        throw new Error("Invalid player state transition: " + this.state + " -> " + nextState);
      }
      const prev = this.state;
      this.state = nextState;
      for (let i3 = 0; i3 < this.listeners.length; i3++) {
        try {
          this.listeners[i3](nextState, prev);
        } catch (e3) {}
      }
      return this.state;
    }
    reset() {
      const prev = this.state;
      this.state = "NONE";
      if (prev !== "NONE") {
        for (let i3 = 0; i3 < this.listeners.length; i3++) {
          try {
            this.listeners[i3]("NONE", prev);
          } catch (e3) {}
        }
      }
    }
    onStateChange(listener) {
      this.listeners.push(listener);
      return () => {
        this.listeners = this.listeners.filter(l3 => l3 !== listener);
      };
    }
    /**
     * Serializes all adapter commands through an internal FIFO promise queue
     * so concurrent user/lifecycle calls never interleave or violate AVPlay state rules.
     */
    enqueue(command) {
      const run = this.queueTail.then(() => Promise.resolve().then(command));
      this.queueTail = run.then(() => void 0, () => void 0);
      return run;
    }
  };

  // src/player/QualityManager.ts
  var TV_BASIC2_CONSTRAINTS = {
    maxWidth: 1920,
    maxHeight: 1080,
    maxBitrateBps: 2e7,
    supportedCodecs: ["h264", "avc1", "hevc", "hvc1", "hev1", "vp9", "mp4v", "aac", "mp4a", "he-aac", "ac3", "ac-3", "eac3", "ec-3", "ac4", "mp3", "opus", "lpcm", "pcm"]
  };
  var BLOCKED_VIDEO_PATTERNS = ["av1", "av01", "dvh1", "dvhe", "dolbyvision"];
  var BLOCKED_AUDIO_PATTERNS = ["dts", "dca", "dtshd", "dts-hd"];
  var QualityManager = class {
    getConstraints() {
      return {
        maxWidth: TV_BASIC2_CONSTRAINTS.maxWidth,
        maxHeight: TV_BASIC2_CONSTRAINTS.maxHeight,
        maxBitrateBps: TV_BASIC2_CONSTRAINTS.maxBitrateBps,
        supportedCodecs: TV_BASIC2_CONSTRAINTS.supportedCodecs.slice()
      };
    }
    isSourceCompatible(source) {
      if (source.width != null && source.width > TV_BASIC2_CONSTRAINTS.maxWidth) {
        return false;
      }
      if (source.height != null && source.height > TV_BASIC2_CONSTRAINTS.maxHeight) {
        return false;
      }
      if (source.bitrateBps != null && source.bitrateBps > TV_BASIC2_CONSTRAINTS.maxBitrateBps) {
        return false;
      }
      if (source.videoCodec) {
        const vc = source.videoCodec.toLowerCase();
        for (let i3 = 0; i3 < BLOCKED_VIDEO_PATTERNS.length; i3++) {
          if (vc.indexOf(BLOCKED_VIDEO_PATTERNS[i3]) !== -1) {
            return false;
          }
        }
      }
      if (source.audioCodec) {
        const ac = source.audioCodec.toLowerCase();
        for (let i3 = 0; i3 < BLOCKED_AUDIO_PATTERNS.length; i3++) {
          if (ac.indexOf(BLOCKED_AUDIO_PATTERNS[i3]) !== -1) {
            return false;
          }
        }
      }
      return true;
    }
  };

  // src/player/SeekController.ts
  var SeekController = class {
    constructor(onCommitSeek, debounceMs = 250) {
      this.pendingDeltaMs = 0;
      this.timer = null;
      this.onCommitSeek = onCommitSeek;
      this.debounceMs = debounceMs;
    }
    requestSeek(deltaMs) {
      this.pendingDeltaMs += deltaMs;
      if (this.timer !== null) {
        clearTimeout(this.timer);
      }
      this.timer = setTimeout(() => {
        this.flush();
      }, this.debounceMs);
    }
    getPendingDeltaMs() {
      return this.pendingDeltaMs;
    }
    flush() {
      if (this.timer !== null) {
        clearTimeout(this.timer);
        this.timer = null;
      }
      const delta = this.pendingDeltaMs;
      this.pendingDeltaMs = 0;
      if (delta === 0) {
        return Promise.resolve();
      }
      return Promise.resolve(this.onCommitSeek(delta));
    }
    cancel() {
      if (this.timer !== null) {
        clearTimeout(this.timer);
        this.timer = null;
      }
      this.pendingDeltaMs = 0;
    }
  };

  // src/player/SubtitleManager.ts
  var DEFAULT_APPEARANCE = {
    fontSize: "medium",
    color: "#FFFFFF",
    background: "translucent",
    defaultDelayMs: 0
  };
  var SubtitleManager = class {
    constructor() {
      this.tracks = [];
      this.activeTrackId = null;
      this.cues = [];
      this.offsetMs = 0;
      this.defaultOffsetMs = 0;
      this.appearance = {
        ...DEFAULT_APPEARANCE
      };
      this.enabled = true;
      this.overlayTarget = null;
      this.embeddedClearTimer = null;
      this.lastRenderedText = "";
    }
    setOverlayTarget(target) {
      this.overlayTarget = target;
      if (target) {
        target.textContent = this.lastRenderedText;
        this.applyAppearanceToTarget();
      }
    }
    setAppearance(appearance) {
      this.appearance = {
        fontSize: appearance.fontSize || "medium",
        color: appearance.color || "#FFFFFF",
        background: appearance.background || "translucent",
        defaultDelayMs: typeof appearance.defaultDelayMs === "number" ? appearance.defaultDelayMs : 0
      };
      this.defaultOffsetMs = this.appearance.defaultDelayMs;
      this.applyAppearanceToTarget();
    }
    getAppearance() {
      return {
        ...this.appearance
      };
    }
    resetOffset() {
      this.offsetMs = this.defaultOffsetMs;
    }
    applyAppearanceToTarget() {
      if (!this.overlayTarget || !this.overlayTarget.style) return;
      const sizeMap = {
        small: "24px",
        medium: "32px",
        large: "42px"
      };
      this.overlayTarget.style.fontSize = sizeMap[this.appearance.fontSize] || "32px";
      this.overlayTarget.style.color = this.appearance.color || "#FFFFFF";
      if (!this.lastRenderedText) {
        this.overlayTarget.style.backgroundColor = "transparent";
        this.overlayTarget.style.padding = "0";
        return;
      }
      if (this.appearance.background === "none") {
        this.overlayTarget.style.backgroundColor = "transparent";
        this.overlayTarget.style.padding = "0";
      } else if (this.appearance.background === "solid") {
        this.overlayTarget.style.backgroundColor = "rgba(8, 9, 13, 0.92)";
        this.overlayTarget.style.padding = "6px 16px";
        this.overlayTarget.style.borderRadius = "8px";
      } else {
        this.overlayTarget.style.backgroundColor = "rgba(8, 9, 13, 0.62)";
        this.overlayTarget.style.padding = "6px 16px";
        this.overlayTarget.style.borderRadius = "8px";
      }
    }
    setTracks(tracks) {
      this.tracks = (tracks || []).slice();
    }
    getTracks() {
      return this.tracks.slice();
    }
    getActiveTrackId() {
      return this.activeTrackId;
    }
    setActiveTrackId(trackId) {
      this.cancelEmbeddedClearTimer();
      this.activeTrackId = trackId;
      if (!trackId) {
        this.cues = [];
        this.renderText("");
      }
    }
    setCues(cues) {
      this.cancelEmbeddedClearTimer();
      this.cues = (cues || []).slice().sort((a3, b2) => a3.startMs - b2.startMs);
      this.renderText("");
    }
    getCues() {
      return this.cues.slice();
    }
    async loadTrack(track, fetcher) {
      this.cancelEmbeddedClearTimer();
      if (!track) {
        this.setActiveTrackId(null);
        return [];
      }
      this.activeTrackId = track.trackId;
      const cues = await fetcher(track.cueUrl);
      if (this.activeTrackId === track.trackId) {
        this.setCues(cues);
      }
      return cues;
    }
    getOffsetMs() {
      return this.offsetMs;
    }
    setOffsetMs(offsetMs) {
      this.offsetMs = offsetMs;
    }
    isEnabled() {
      return this.enabled;
    }
    setEnabled(enabled) {
      this.enabled = enabled;
      if (!enabled) {
        this.renderText("");
      }
    }
    onCurrentPlayTime(currentMs) {
      if (!this.enabled || this.cues.length === 0) {
        return "";
      }
      const effectiveMs = currentMs - this.offsetMs;
      const activeLines = [];
      for (let i3 = 0; i3 < this.cues.length; i3++) {
        const cue = this.cues[i3];
        if (cue.startMs <= effectiveMs && effectiveMs <= cue.endMs) {
          if (cue.text) {
            activeLines.push(cue.text);
          }
        }
      }
      const nextText = activeLines.join("\n");
      this.renderText(nextText);
      return nextText;
    }
    onEmbeddedSubtitleChange(durationMs, text) {
      if (!this.enabled) return;
      this.cancelEmbeddedClearTimer();
      const cleanText = text || "";
      this.renderText(cleanText);
      if (cleanText && durationMs > 0) {
        this.embeddedClearTimer = setTimeout(() => {
          this.embeddedClearTimer = null;
          this.renderText("");
        }, durationMs);
      }
    }
    getCurrentText() {
      return this.lastRenderedText;
    }
    clear() {
      this.cancelEmbeddedClearTimer();
      this.tracks = [];
      this.activeTrackId = null;
      this.cues = [];
      this.offsetMs = this.defaultOffsetMs;
      this.renderText("");
    }
    cancelEmbeddedClearTimer() {
      if (this.embeddedClearTimer !== null) {
        clearTimeout(this.embeddedClearTimer);
        this.embeddedClearTimer = null;
      }
    }
    renderText(text) {
      if (text === this.lastRenderedText && this.overlayTarget && this.overlayTarget.textContent === text) {
        return;
      }
      this.lastRenderedText = text;
      if (this.overlayTarget) {
        this.overlayTarget.textContent = text;
        this.applyAppearanceToTarget();
      }
    }
  };

  // src/player/PlayerController.ts
  function formatFriendlyPlaybackError(err) {
    if (err instanceof ApiError) {
      if (err.status === 422 || err.code === "INCOMPATIBLE_SOURCE" || err.code === "UNSUPPORTED_ON_DEVICE") {
        return err.message || "This video source is not compatible with your TV (supports up to 1080p H.264/HEVC, no DTS/AV1).";
      }
      if (err.status === 404 || err.code === "NOT_FOUND" || err.code === "NO_IN_APP_SOURCE") {
        return err.message || "No playable stream was found for this title.";
      }
      return err.message || "Unable to start playback.";
    }
    return err instanceof Error ? err.message : String(err);
  }
  var PlayerController = class {
    constructor(options) {
      this.sessionToken = null;
      this.activeDetails = null;
      this.activeEpisode = null;
      this.activeSourceOverride = null;
      this.activeProfileId = "default";
      this.activePreferredSubtitleLang = "en";
      this.autoplayNext = true;
      this.isOpen = false;
      this.sourceLabel = "";
      this.displayTitle = "";
      this.currentMs = 0;
      this.durationMs = 0;
      this.buffering = false;
      this.selectedSource = null;
      this.alternativeSources = [];
      this.errorMessage = null;
      this.errorDetails = [];
      this.progressTimer = null;
      this.playRequestSeq = 0;
      this.apiClient = options.apiClient;
      this.callbacks = options.callbacks || {};
      this.stateManager = new PlayerStateManager();
      this.audioTrackManager = new AudioTrackManager();
      this.subtitleManager = new SubtitleManager();
      this.qualityManager = new QualityManager();
      this.playbackQueue = new PlaybackQueue();
      if (options.adapter) {
        this.adapter = options.adapter;
        this.usingAvPlay = Boolean(options.usingAvPlay);
      } else if (getGlobalAvPlay()) {
        this.adapter = new AVPlayAdapter();
        this.usingAvPlay = true;
      } else {
        this.adapter = new HTML5Adapter(options.getVideoElement);
        this.usingAvPlay = false;
      }
      this.seekController = new SeekController(deltaMs => this.executeSeek(deltaMs), 250);
      this.lifecycleManager = new LifecycleManager({
        stateManager: this.stateManager,
        suspend: () => this.suspend(),
        restore: () => this.restore(),
        onResumeReady: () => this.play()
      });
      this.stateManager.onStateChange(() => {
        this.emitSnapshot();
      });
      this.adapter.setCallbacks({
        onBufferingStart: () => {
          this.buffering = true;
          this.emitSnapshot();
        },
        onBufferingComplete: () => {
          this.buffering = false;
          this.emitSnapshot();
        },
        onCurrentPlayTime: ms => {
          this.currentMs = ms;
          const d3 = this.adapter.getDuration();
          if (d3 > 0) this.durationMs = d3;
          this.subtitleManager.onCurrentPlayTime(ms);
          this.emitSnapshot();
        },
        onStreamCompleted: () => {
          const nextEp = this.autoplayNext ? this.playbackQueue.advanceToNextEpisode() : null;
          if (nextEp && this.activeDetails) {
            this.reportProgress(true);
            this.playEpisode(this.activeDetails, nextEp, this.activeProfileId, this.activePreferredSubtitleLang, {
              skipCloseProgressReport: true
            }).catch(err => {
              const msg = formatFriendlyPlaybackError(err);
              this.errorMessage = msg;
              if (this.callbacks.onToast) {
                this.callbacks.onToast("Playback failed: " + msg);
              }
              this.emitSnapshot();
            });
          } else {
            this.stopAndClose(true);
          }
        },
        onError: err => {
          this.errorMessage = err;
          this.apiClient.sendTelemetry({
            level: "ERROR",
            component: "PlayerController",
            message: "Playback adapter error: " + err
          });
          if (this.callbacks.onToast) {
            this.callbacks.onToast("Playback error: " + err);
          }
          this.emitSnapshot();
        },
        onSubtitleChange: (durationMs, text) => {
          this.subtitleManager.onEmbeddedSubtitleChange(durationMs, text);
        }
      });
    }
    isUsingAvPlay() {
      return this.usingAvPlay;
    }
    setSubtitleOverlayTarget(target) {
      this.subtitleManager.setOverlayTarget(target);
    }
    setSubtitleAppearance(appearance) {
      this.subtitleManager.setAppearance(appearance);
      this.subtitleManager.setOffsetMs(appearance.defaultDelayMs || 0);
      this.subtitleManager.onCurrentPlayTime(this.currentMs);
      this.emitSnapshot();
    }
    setAutoplayNext(enabled) {
      this.autoplayNext = Boolean(enabled);
      this.emitSnapshot();
    }
    getActiveDetails() {
      return this.activeDetails;
    }
    getSnapshot() {
      return {
        open: this.isOpen,
        state: this.stateManager.getState(),
        usingAvPlay: this.usingAvPlay,
        title: this.displayTitle,
        sourceLabel: this.sourceLabel,
        currentMs: this.currentMs,
        durationMs: this.durationMs,
        buffering: this.buffering,
        audioTracks: this.audioTrackManager.getSupportedTracks(),
        allAudioTracks: this.audioTrackManager.getAllTracks(),
        activeAudioIndex: this.audioTrackManager.getActiveTrackIndex(),
        subtitles: this.subtitleManager.getTracks(),
        activeSubtitleId: this.subtitleManager.getActiveTrackId(),
        subtitleOffsetMs: this.subtitleManager.getOffsetMs(),
        subtitleAppearance: this.subtitleManager.getAppearance(),
        selectedSource: this.selectedSource,
        alternativeSources: this.alternativeSources.slice(),
        autoplayNext: this.autoplayNext,
        nextEpisode: this.playbackQueue.getNextEpisode(),
        errorMessage: this.errorMessage,
        errorDetails: this.errorDetails.slice()
      };
    }
    async playTitle(details, profileId = "default", preferredSubtitleLang = "en", sourceOverride) {
      if (details.episodes && details.episodes.length > 0) {
        let targetEp = details.episodes[0];
        if (details.resumeEpisodeId) {
          const found = details.episodes.find(e3 => e3.id === details.resumeEpisodeId || e3.mediaId === details.resumeEpisodeId);
          if (found) targetEp = found;
        }
        this.playbackQueue.setEpisodes(details.episodes, targetEp.id);
        await this.playEpisode(details, targetEp, profileId, preferredSubtitleLang, {
          sourceOverride: sourceOverride || null
        });
        return;
      }
      this.playbackQueue.setEpisodes([], null);
      await this.playEpisode(details, null, profileId, preferredSubtitleLang, {
        sourceOverride: sourceOverride || null
      });
    }
    async playEpisode(details, episode, profileId = "default", preferredSubtitleLang = "en", options) {
      const reqSeq = ++this.playRequestSeq;
      await this.stopAndClose(false, options && options.skipCloseProgressReport === true, false);
      if (reqSeq !== this.playRequestSeq) {
        return;
      }
      this.activeDetails = details;
      this.activeEpisode = episode;
      this.activeSourceOverride = options && options.sourceOverride ? options.sourceOverride : null;
      this.activeProfileId = profileId;
      this.activePreferredSubtitleLang = preferredSubtitleLang;
      this.errorMessage = null;
      this.errorDetails = [];
      this.selectedSource = null;
      this.alternativeSources = [];
      if (details.episodes && details.episodes.length > 0 && episode) {
        this.playbackQueue.setEpisodes(details.episodes, episode.id);
      }
      const constraints = this.qualityManager.getConstraints();
      const override = this.activeSourceOverride;
      let resolved;
      try {
        resolved = await this.apiClient.resolvePlayback({
          providerId: override ? override.providerId : details.providerId,
          mediaId: episode ? episode.mediaId : override ? override.mediaId : details.mediaId,
          canonicalId: details.canonicalId,
          episodeId: episode ? episode.id : null,
          profileId,
          lang: preferredSubtitleLang === "off" ? "en" : preferredSubtitleLang,
          sourceId: override && override.sourceId ? override.sourceId : null,
          maxWidth: constraints.maxWidth,
          maxHeight: constraints.maxHeight,
          maxBitrateBps: constraints.maxBitrateBps,
          supportedCodecs: constraints.supportedCodecs
        });
      } catch (err) {
        if (reqSeq !== this.playRequestSeq) {
          return;
        }
        this.isOpen = true;
        this.buffering = false;
        this.displayTitle = episode ? details.title + " - " + (episode.title || "Episode") : details.title;
        this.sourceLabel = override ? override.providerId : details.providerId;
        this.errorMessage = formatFriendlyPlaybackError(err);
        this.errorDetails = err instanceof ApiError && err.details ? err.details : [];
        this.emitSnapshot();
        throw err;
      }
      if (reqSeq !== this.playRequestSeq) {
        if (resolved.status === "OK" && resolved.sessionToken) {
          this.apiClient.closePlayback(resolved.sessionToken).catch(() => void 0);
        }
        return;
      }
      if (resolved.status === "EXTERNAL_APP_ONLY") {
        if (this.callbacks.onExternalAction) {
          this.callbacks.onExternalAction(resolved);
        }
        return;
      }
      const effectiveResolved = options && typeof options.resumePositionMsOverride === "number" && options.resumePositionMsOverride > 0 ? {
        ...resolved,
        resumePositionMs: options.resumePositionMsOverride
      } : resolved;
      await this.startResolvedSession(details, episode, effectiveResolved, preferredSubtitleLang, reqSeq);
    }
    async switchSource(source) {
      if (!this.activeDetails) return;
      const resumeAt = this.currentMs > 0 ? this.currentMs : 0;
      await this.playEpisode(this.activeDetails, this.activeEpisode, this.activeProfileId, this.activePreferredSubtitleLang, {
        sourceOverride: {
          providerId: source.providerId,
          mediaId: this.activeEpisode ? this.activeEpisode.mediaId : this.activeDetails.mediaId,
          sourceId: source.sourceId
        },
        resumePositionMsOverride: resumeAt
      });
    }
    async retryPlayback() {
      if (!this.activeDetails) return;
      await this.playEpisode(this.activeDetails, this.activeEpisode, this.activeProfileId, this.activePreferredSubtitleLang, {
        sourceOverride: this.activeSourceOverride,
        resumePositionMsOverride: this.currentMs > 0 ? this.currentMs : void 0
      });
    }
    async startResolvedSession(details, episode, resolved, preferredSubtitleLang, reqSeq) {
      if (reqSeq !== this.playRequestSeq) {
        this.apiClient.closePlayback(resolved.sessionToken).catch(() => void 0);
        return;
      }
      this.sessionToken = resolved.sessionToken;
      this.isOpen = true;
      this.buffering = true;
      this.currentMs = resolved.resumePositionMs || 0;
      this.durationMs = episode && episode.durationMs || details.durationMs || 0;
      this.displayTitle = episode ? details.title + " - " + (episode.title || "Episode") : details.title;
      this.selectedSource = resolved.selectedSource;
      this.alternativeSources = resolved.alternativeSources || [];
      this.sourceLabel = resolved.selectedSource.label + " (" + resolved.container + (resolved.selectedSource.height ? " " + resolved.selectedSource.height + "p" : "") + ")";
      this.playbackQueue.setSources(resolved.selectedSource, resolved.alternativeSources);
      this.audioTrackManager.loadFromBackend(resolved.audioTracks);
      this.subtitleManager.setTracks(resolved.subtitles);
      if (resolved.subtitles && resolved.subtitles.length > 0 && preferredSubtitleLang.toLowerCase() !== "off") {
        const preferred = resolved.subtitles.find(s3 => s3.lang && s3.lang.toLowerCase() === preferredSubtitleLang.toLowerCase()) || resolved.subtitles[0];
        this.subtitleManager.loadTrack(preferred, url => this.apiClient.fetchSubtitles(url)).catch(() => void 0);
      }
      this.emitSnapshot();
      const gatewayUrl = this.apiClient.resolveUrl(resolved.streamUrl);
      const targetToken = resolved.sessionToken;
      const isAborted = () => !this.isOpen || this.sessionToken !== targetToken || reqSeq !== this.playRequestSeq;
      await this.stateManager.enqueue(async () => {
        if (isAborted()) {
          return;
        }
        try {
          await this.adapter.open(gatewayUrl);
          if (isAborted()) {
            try {
              await this.adapter.close();
            } catch (closeErr) {}
            this.stateManager.reset();
            this.buffering = false;
            this.emitSnapshot();
            return;
          }
          this.stateManager.transition("IDLE");
          this.stateManager.transition("PREPARING");
          await this.adapter.prepareAsync();
          if (isAborted()) {
            try {
              await this.adapter.stop();
            } catch (stopErr) {}
            try {
              await this.adapter.close();
            } catch (closeErr) {}
            this.stateManager.reset();
            this.buffering = false;
            this.emitSnapshot();
            return;
          }
          this.stateManager.transition("READY");
          const adapterTracks = this.adapter.getTracks();
          if (adapterTracks.length > 0) {
            this.audioTrackManager.mergeAdapterTracks(adapterTracks);
          }
          const dur = this.adapter.getDuration();
          if (dur > 0) this.durationMs = dur;
          if (resolved.resumePositionMs > 0 && typeof this.adapter.seekTo === "function") {
            await this.adapter.seekTo(resolved.resumePositionMs);
            if (isAborted()) {
              try {
                await this.adapter.stop();
              } catch (stopErr) {}
              try {
                await this.adapter.close();
              } catch (closeErr) {}
              this.stateManager.reset();
              this.buffering = false;
              this.emitSnapshot();
              return;
            }
          }
          if (this.lifecycleManager.isHidden() || this.lifecycleManager.hasPendingSuspend()) {
            this.buffering = false;
            this.emitSnapshot();
            return;
          }
          await this.adapter.play();
          this.stateManager.transition("PLAYING");
          this.buffering = false;
          this.startProgressTimer();
          this.emitSnapshot();
        } catch (err) {
          this.stopProgressTimer();
          this.buffering = false;
          const msg = err instanceof Error ? err.message : String(err);
          this.errorMessage = msg;
          const tokenToClose = this.sessionToken;
          this.sessionToken = null;
          if (tokenToClose) {
            this.apiClient.closePlayback(tokenToClose).catch(() => void 0);
          }
          try {
            await this.adapter.stop();
          } catch (stopErr) {}
          try {
            await this.adapter.close();
          } catch (closeErr) {}
          this.stateManager.reset();
          this.emitSnapshot();
          throw err;
        }
      });
    }
    togglePlayPause() {
      const state = this.stateManager.getState();
      if (state === "PLAYING") {
        return this.pause();
      }
      if (state === "PAUSED") {
        return this.play();
      }
      return Promise.resolve();
    }
    play() {
      return this.stateManager.enqueue(async () => {
        const state = this.stateManager.getState();
        if (state === "PAUSED" || state === "READY") {
          await this.adapter.play();
          this.stateManager.transition("PLAYING");
          this.buffering = false;
          this.startProgressTimer();
          this.emitSnapshot();
        }
      });
    }
    pause() {
      return this.stateManager.enqueue(async () => {
        if (this.stateManager.getState() === "PLAYING") {
          await this.adapter.pause();
          this.stateManager.transition("PAUSED");
          this.reportProgress(false);
        }
      });
    }
    suspend() {
      return this.stateManager.enqueue(async () => {
        const state = this.stateManager.getState();
        if (state === "PLAYING") {
          await this.adapter.suspend();
          this.stateManager.transition("SUSPENDED_PLAYING");
        } else if (state === "PAUSED") {
          await this.adapter.suspend();
          this.stateManager.transition("SUSPENDED_PAUSED");
        }
      });
    }
    restore() {
      return this.stateManager.enqueue(async () => {
        const state = this.stateManager.getState();
        if (state === "SUSPENDED_PLAYING") {
          await this.adapter.restore();
          this.stateManager.transition("PLAYING");
        } else if (state === "SUSPENDED_PAUSED") {
          await this.adapter.restore();
          this.stateManager.transition("PAUSED");
        }
      });
    }
    seekRelative(deltaMs) {
      this.seekController.requestSeek(deltaMs);
    }
    executeSeek(deltaMs) {
      return this.stateManager.enqueue(async () => {
        const state = this.stateManager.getState();
        if (state !== "PLAYING" && state !== "PAUSED") {
          return;
        }
        if (deltaMs > 0) {
          await this.adapter.jumpForward(deltaMs);
        } else if (deltaMs < 0) {
          await this.adapter.jumpBackward(Math.abs(deltaMs));
        }
        this.currentMs = this.adapter.getCurrentTime();
        this.subtitleManager.onCurrentPlayTime(this.currentMs);
        this.emitSnapshot();
      });
    }
    async selectAudioTrack(trackIndex) {
      const target = this.audioTrackManager.getAllTracks().find(t3 => t3.index === trackIndex);
      const originalTrackIndex = this.audioTrackManager.getActiveTrackIndex();
      const ok = await this.audioTrackManager.selectAudioTrack(trackIndex, this.adapter);
      if (ok) {
        this.emitSnapshot();
        return true;
      }
      if (target && !target.supported) {
        if (this.callbacks.onToast) {
          this.callbacks.onToast("Audio format " + (target.codec || "unsupported") + " is not supported by this TV.");
        }
        this.emitSnapshot();
        return false;
      }
      if (this.usingAvPlay && target) {
        const recovered = await this.reopenForAudioTrackSwitch(trackIndex, originalTrackIndex);
        if (recovered) {
          this.emitSnapshot();
          return true;
        }
      }
      if (target && this.callbacks.onToast) {
        this.callbacks.onToast("Audio track switch unavailable mid-stream; active track unchanged.");
      }
      this.emitSnapshot();
      return false;
    }
    async selectSubtitleTrack(trackId) {
      if (!trackId) {
        this.subtitleManager.setActiveTrackId(null);
        this.emitSnapshot();
        return;
      }
      const track = this.subtitleManager.getTracks().find(t3 => t3.trackId === trackId) || null;
      await this.subtitleManager.loadTrack(track, url => this.apiClient.fetchSubtitles(url));
      this.subtitleManager.onCurrentPlayTime(this.currentMs);
      this.emitSnapshot();
    }
    setSubtitleOffsetMs(offsetMs) {
      this.subtitleManager.setOffsetMs(offsetMs);
      this.subtitleManager.onCurrentPlayTime(this.currentMs);
      this.emitSnapshot();
    }
    resetSubtitleOffset() {
      this.subtitleManager.resetOffset();
      this.subtitleManager.onCurrentPlayTime(this.currentMs);
      this.emitSnapshot();
    }
    async stopAndClose(completed = false, skipProgressReport = false, bumpPlaySeq = true) {
      if (bumpPlaySeq) {
        this.playRequestSeq += 1;
      }
      this.seekController.cancel();
      this.stopProgressTimer();
      const tokenToClose = this.sessionToken;
      const hadOpen = this.isOpen;
      if (!skipProgressReport && hadOpen && this.activeDetails) {
        const dur = this.durationMs || this.adapter.getDuration();
        const pos = this.currentMs || this.adapter.getCurrentTime();
        const isCompleted = completed || dur > 0 && pos >= dur * 0.9;
        this.reportProgress(isCompleted);
      }
      this.sessionToken = null;
      this.isOpen = false;
      this.buffering = false;
      this.errorMessage = null;
      this.errorDetails = [];
      this.selectedSource = null;
      this.alternativeSources = [];
      this.subtitleManager.clear();
      this.audioTrackManager.clear();
      await this.stateManager.enqueue(async () => {
        if (this.stateManager.getState() !== "NONE") {
          try {
            await this.adapter.stop();
          } catch (e3) {}
          try {
            await this.adapter.close();
          } catch (e3) {}
          this.stateManager.reset();
        }
      });
      if (tokenToClose) {
        this.apiClient.closePlayback(tokenToClose).catch(() => void 0);
      }
      this.emitSnapshot();
    }
    dispose() {
      this.stopProgressTimer();
      this.seekController.cancel();
      this.lifecycleManager.dispose();
    }
    startProgressTimer() {
      this.stopProgressTimer();
      this.progressTimer = setInterval(() => {
        if (this.isOpen && this.stateManager.getState() === "PLAYING") {
          this.reportProgress(false);
        }
      }, 1e4);
    }
    stopProgressTimer() {
      if (this.progressTimer !== null) {
        clearInterval(this.progressTimer);
        this.progressTimer = null;
      }
    }
    reportProgress(completed) {
      if (!this.activeDetails) return;
      const pos = Math.max(0, Math.floor(this.currentMs));
      const dur = Math.max(0, Math.floor(this.durationMs));
      const override = this.activeSourceOverride;
      this.apiClient.reportProgress({
        profileId: this.activeProfileId,
        canonicalId: this.activeDetails.canonicalId,
        providerId: override ? override.providerId : this.activeDetails.providerId,
        mediaId: this.activeEpisode ? this.activeEpisode.mediaId : override ? override.mediaId : this.activeDetails.mediaId,
        episodeId: this.activeEpisode ? this.activeEpisode.id : null,
        title: this.activeDetails.title,
        posterArtworkToken: this.activeDetails.posterArtworkToken || null,
        positionMs: pos,
        durationMs: dur,
        completed
      }).catch(() => void 0);
    }
    async reopenForAudioTrackSwitch(trackIndex, fallbackTrackIndex) {
      const token = this.sessionToken;
      const selectedSource = this.selectedSource;
      if (!token || !selectedSource) {
        return false;
      }
      const resumeMs = Math.max(this.currentMs, this.adapter.getCurrentTime());
      const subtitleTrackId = this.subtitleManager.getActiveTrackId();
      const subtitleOffsetMs = this.subtitleManager.getOffsetMs();
      const shouldResumePlayback = this.stateManager.getState() === "PLAYING";
      const gatewayUrl = this.apiClient.resolveUrl("/gateway/" + token + "/master");
      const reopen = async nextTrackIndex => {
        try {
          this.stopProgressTimer();
          this.buffering = true;
          this.emitSnapshot();
          try {
            await this.adapter.stop();
          } catch (_err) {}
          try {
            await this.adapter.close();
          } catch (_err) {}
          this.stateManager.reset();
          await this.adapter.open(gatewayUrl);
          this.stateManager.transition("IDLE");
          this.stateManager.transition("PREPARING");
          await this.adapter.prepareAsync();
          this.stateManager.transition("READY");
          const adapterTracks = this.adapter.getTracks();
          if (adapterTracks.length > 0) {
            this.audioTrackManager.mergeAdapterTracks(adapterTracks);
          }
          if (nextTrackIndex !== null) {
            const selected = await this.audioTrackManager.selectAudioTrack(nextTrackIndex, this.adapter);
            if (!selected) {
              return false;
            }
          }
          const dur = this.adapter.getDuration();
          if (dur > 0) {
            this.durationMs = dur;
          }
          if (resumeMs > 0 && typeof this.adapter.seekTo === "function") {
            await this.adapter.seekTo(resumeMs);
          }
          if (subtitleTrackId) {
            this.subtitleManager.setActiveTrackId(subtitleTrackId);
          }
          this.subtitleManager.setOffsetMs(subtitleOffsetMs);
          this.subtitleManager.onCurrentPlayTime(resumeMs);
          if (this.lifecycleManager.isHidden() || this.lifecycleManager.hasPendingSuspend()) {
            this.buffering = false;
            this.emitSnapshot();
            return true;
          }
          await this.adapter.play();
          this.stateManager.transition("PLAYING");
          if (!shouldResumePlayback) {
            await this.adapter.pause();
            this.stateManager.transition("PAUSED");
          } else {
            this.startProgressTimer();
          }
          this.currentMs = resumeMs;
          this.buffering = false;
          return true;
        } catch (_err) {
          try {
            await this.adapter.stop();
          } catch (_stopErr) {}
          try {
            await this.adapter.close();
          } catch (_closeErr) {}
          this.stateManager.reset();
          this.buffering = false;
          return false;
        }
      };
      const switched = await this.stateManager.enqueue(() => reopen(trackIndex));
      if (switched) {
        return true;
      }
      if (fallbackTrackIndex === null || fallbackTrackIndex === trackIndex) {
        return false;
      }
      await this.stateManager.enqueue(() => reopen(fallbackTrackIndex));
      return false;
    }
    emitSnapshot() {
      if (this.callbacks.onSnapshot) {
        this.callbacks.onSnapshot(this.getSnapshot());
      }
    }
  };

  // src/components/Icons.tsx
  function Icon(props) {
    const size = props.size || 22;
    const cls = props.className ? "ui-icon " + props.className : "ui-icon";
    const common = {
      width: size,
      height: size,
      viewBox: "0 0 24 24",
      fill: "none",
      stroke: "currentColor",
      "stroke-width": "2",
      "stroke-linecap": "round",
      "stroke-linejoin": "round",
      class: cls,
      "aria-hidden": true
    };
    switch (props.name) {
      case "home":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M3 10.5L12 3l9 7.5"
        }), /* @__PURE__ */k("path", {
          d: "M5 9.5V20a1 1 0 0 0 1 1h4.5v-6h3v6H18a1 1 0 0 0 1-1V9.5"
        }));
      case "movies":
      case "film":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("rect", {
          x: "3",
          y: "4",
          width: "18",
          height: "16",
          rx: "2"
        }), /* @__PURE__ */k("line", {
          x1: "7",
          y1: "4",
          x2: "7",
          y2: "20"
        }), /* @__PURE__ */k("line", {
          x1: "17",
          y1: "4",
          x2: "17",
          y2: "20"
        }), /* @__PURE__ */k("line", {
          x1: "3",
          y1: "9",
          x2: "21",
          y2: "9"
        }), /* @__PURE__ */k("line", {
          x1: "3",
          y1: "15",
          x2: "21",
          y2: "15"
        }));
      case "series":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("rect", {
          x: "3",
          y: "5",
          width: "18",
          height: "13",
          rx: "2"
        }), /* @__PURE__ */k("line", {
          x1: "8",
          y1: "21",
          x2: "16",
          y2: "21"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "18",
          x2: "12",
          y2: "21"
        }));
      case "anime":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M12 2l2.6 6.8L21.5 11l-6.9 2.2L12 20l-2.6-6.8L2.5 11l6.9-2.2L12 2z"
        }));
      case "library":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7z"
        }));
      case "watchlist":
      case "bookmark":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M6 4a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v17l-6-4-6 4V4z"
        }));
      case "search":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("circle", {
          cx: "11",
          cy: "11",
          r: "7"
        }), /* @__PURE__ */k("line", {
          x1: "21",
          y1: "21",
          x2: "16.5",
          y2: "16.5"
        }));
      case "live":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("circle", {
          cx: "12",
          cy: "12",
          r: "2.5"
        }), /* @__PURE__ */k("path", {
          d: "M16.2 7.8a6 6 0 0 1 0 8.4"
        }), /* @__PURE__ */k("path", {
          d: "M7.8 16.2a6 6 0 0 1 0-8.4"
        }), /* @__PURE__ */k("path", {
          d: "M19 5a10 10 0 0 1 0 14"
        }), /* @__PURE__ */k("path", {
          d: "M5 19a10 10 0 0 1 0-14"
        }));
      case "settings":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("circle", {
          cx: "12",
          cy: "12",
          r: "3"
        }), /* @__PURE__ */k("path", {
          d: "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.6 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.6a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"
        }));
      case "play":
        return /* @__PURE__ */k("svg", {
          ...common,
          fill: "currentColor",
          stroke: "none"
        }, /* @__PURE__ */k("polygon", {
          points: "6,4 20,12 6,20"
        }));
      case "pause":
        return /* @__PURE__ */k("svg", {
          ...common,
          fill: "currentColor",
          stroke: "none"
        }, /* @__PURE__ */k("rect", {
          x: "6",
          y: "4",
          width: "4",
          height: "16",
          rx: "1"
        }), /* @__PURE__ */k("rect", {
          x: "14",
          y: "4",
          width: "4",
          height: "16",
          rx: "1"
        }));
      case "info":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("circle", {
          cx: "12",
          cy: "12",
          r: "9"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "16",
          x2: "12",
          y2: "12"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "8",
          x2: "12.01",
          y2: "8"
        }));
      case "refresh":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M21 12a9 9 0 1 1-2.64-6.36"
        }), /* @__PURE__ */k("polyline", {
          points: "21 3 21 9 15 9"
        }));
      case "compass":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("circle", {
          cx: "12",
          cy: "12",
          r: "9"
        }), /* @__PURE__ */k("polygon", {
          points: "16.2 7.8 14 14 7.8 16.2 10 10 16.2 7.8"
        }));
      case "server":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("rect", {
          x: "3",
          y: "4",
          width: "18",
          height: "6",
          rx: "2"
        }), /* @__PURE__ */k("rect", {
          x: "3",
          y: "14",
          width: "18",
          height: "6",
          rx: "2"
        }), /* @__PURE__ */k("line", {
          x1: "7",
          y1: "7",
          x2: "7.01",
          y2: "7"
        }), /* @__PURE__ */k("line", {
          x1: "7",
          y1: "17",
          x2: "7.01",
          y2: "17"
        }));
      case "alert":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M12 3l9.5 17h-19L12 3z"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "10",
          x2: "12",
          y2: "14"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "17",
          x2: "12.01",
          y2: "17"
        }));
      case "close":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("line", {
          x1: "18",
          y1: "6",
          x2: "6",
          y2: "18"
        }), /* @__PURE__ */k("line", {
          x1: "6",
          y1: "6",
          x2: "18",
          y2: "18"
        }));
      case "check":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("polyline", {
          points: "20 6 9 17 4 12"
        }));
      case "back":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("line", {
          x1: "19",
          y1: "12",
          x2: "5",
          y2: "12"
        }), /* @__PURE__ */k("polyline", {
          points: "12 19 5 12 12 5"
        }));
      case "rewind":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("polygon", {
          points: "11 19 2 12 11 5 11 19"
        }), /* @__PURE__ */k("polygon", {
          points: "22 19 13 12 22 5 22 19"
        }));
      case "forward":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("polygon", {
          points: "13 19 22 12 13 5 13 19"
        }), /* @__PURE__ */k("polygon", {
          points: "2 19 11 12 2 5 2 19"
        }));
      case "audio":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("polygon", {
          points: "11 5 6 9 2 9 2 15 6 15 11 19 11 5"
        }), /* @__PURE__ */k("path", {
          d: "M15.54 8.46a5 5 0 0 1 0 7.07"
        }), /* @__PURE__ */k("path", {
          d: "M19.07 4.93a10 10 0 0 1 0 14.14"
        }));
      case "subtitles":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("rect", {
          x: "2",
          y: "5",
          width: "20",
          height: "14",
          rx: "2"
        }), /* @__PURE__ */k("line", {
          x1: "6",
          y1: "13",
          x2: "12",
          y2: "13"
        }), /* @__PURE__ */k("line", {
          x1: "15",
          y1: "13",
          x2: "18",
          y2: "13"
        }), /* @__PURE__ */k("line", {
          x1: "6",
          y1: "16",
          x2: "9",
          y2: "16"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "16",
          x2: "18",
          y2: "16"
        }));
      case "layers":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("polygon", {
          points: "12 2 2 7 12 12 22 7 12 2"
        }), /* @__PURE__ */k("polyline", {
          points: "2 17 12 22 22 17"
        }), /* @__PURE__ */k("polyline", {
          points: "2 12 12 17 22 12"
        }));
      case "sliders":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("line", {
          x1: "4",
          y1: "21",
          x2: "4",
          y2: "14"
        }), /* @__PURE__ */k("line", {
          x1: "4",
          y1: "10",
          x2: "4",
          y2: "3"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "21",
          x2: "12",
          y2: "12"
        }), /* @__PURE__ */k("line", {
          x1: "12",
          y1: "8",
          x2: "12",
          y2: "3"
        }), /* @__PURE__ */k("line", {
          x1: "20",
          y1: "21",
          x2: "20",
          y2: "16"
        }), /* @__PURE__ */k("line", {
          x1: "20",
          y1: "12",
          x2: "20",
          y2: "3"
        }), /* @__PURE__ */k("line", {
          x1: "1",
          y1: "14",
          x2: "7",
          y2: "14"
        }), /* @__PURE__ */k("line", {
          x1: "9",
          y1: "8",
          x2: "15",
          y2: "8"
        }), /* @__PURE__ */k("line", {
          x1: "17",
          y1: "16",
          x2: "23",
          y2: "16"
        }));
      case "user":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"
        }), /* @__PURE__ */k("circle", {
          cx: "12",
          cy: "7",
          r: "4"
        }));
      case "shield":
        return /* @__PURE__ */k("svg", {
          ...common
        }, /* @__PURE__ */k("path", {
          d: "M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"
        }));
    }
  }

  // src/components/MediaCard.tsx
  function fallbackIconForType(mediaType) {
    const mt = String(mediaType || "").toUpperCase();
    if (mt === "SERIES") return "series";
    if (mt === "ANIME") return "anime";
    if (mt === "LIVE") return "live";
    return "movies";
  }
  function MediaCard(props) {
    const {
      item,
      apiClient,
      onSelect,
      selected,
      loading,
      disabled,
      unavailable
    } = props;
    const imgUrl = apiClient.artworkUrl(item.posterArtworkUrl, item.posterArtworkToken, 300);
    const [imgError, setImgError] = d2(false);
    h2(() => {
      setImgError(false);
    }, [imgUrl]);
    let progressPct = 0;
    if (item.resumePositionMs && item.durationMs && item.durationMs > 0) {
      progressPct = Math.min(100, Math.max(0, Math.round(item.resumePositionMs / item.durationMs * 100)));
    }
    const isUnavailable = Boolean(unavailable || item.unavailable);
    const isDisabled = Boolean(disabled);
    const isLoading = Boolean(loading);
    const subParts = [];
    if (item.mediaType) subParts.push(item.mediaType);
    if (item.year) subParts.push(String(item.year));
    const badges = item.providerNames && item.providerNames.length > 0 ? item.providerNames.slice(0, 2) : item.providerId && item.providerId !== "tmdb" ? [item.providerId] : [];
    let cardClass = "media-card focusable";
    if (selected) cardClass += " selected";
    if (isLoading) cardClass += " is-loading";
    if (isUnavailable) cardClass += " is-unavailable";
    if (isDisabled) cardClass += " is-disabled";
    return /* @__PURE__ */k("button", {
      type: "button",
      class: cardClass,
      disabled: isDisabled,
      "aria-label": item.title + (isUnavailable ? " (Metadata Only)" : ""),
      onClick: () => {
        if (!isDisabled) {
          onSelect(item.id || item.canonicalId);
        }
      }
    }, /* @__PURE__ */k("div", {
      class: "card-poster-wrap"
    }, imgUrl && !imgError ? /* @__PURE__ */k("img", {
      src: imgUrl,
      alt: item.title,
      onError: () => setImgError(true)
    }) : /* @__PURE__ */k("div", {
      class: "card-poster-fallback",
      "aria-label": "Poster unavailable"
    }, /* @__PURE__ */k("span", {
      class: "fallback-icon-wrap"
    }, /* @__PURE__ */k(Icon, {
      name: fallbackIconForType(item.mediaType),
      size: 40
    })), /* @__PURE__ */k("span", {
      class: "fallback-type"
    }, item.mediaType || "MEDIA")), /* @__PURE__ */k("div", {
      class: "card-poster-vignette",
      "aria-hidden": "true"
    }), badges.length > 0 ? /* @__PURE__ */k("div", {
      class: "card-badge-row"
    }, badges.map(b2 => /* @__PURE__ */k("span", {
      key: b2,
      class: "card-source-badge"
    }, b2))) : null, isUnavailable ? /* @__PURE__ */k("div", {
      class: "card-unavailable-pill"
    }, "Check Sources") : null, progressPct > 0 ? /* @__PURE__ */k("div", {
      class: "card-progress-track"
    }, /* @__PURE__ */k("div", {
      class: "card-progress-fill",
      style: {
        width: progressPct + "%"
      }
    })) : null), /* @__PURE__ */k("div", {
      class: "card-title"
    }, item.title), /* @__PURE__ */k("div", {
      class: "card-sub"
    }, subParts.join(" \u2022 ") || "Stream"));
  }

  // src/components/BrowseView.tsx
  function formatClockTime(epochMs) {
    const d3 = new Date(epochMs);
    const hh = d3.getHours();
    const mm = d3.getMinutes();
    return (hh < 10 ? "0" : "") + hh + ":" + (mm < 10 ? "0" : "") + mm;
  }
  var MOVIE_GENRES = ["", "Action", "Comedy", "Drama", "Sci-Fi", "Documentary"];
  var SERIES_GENRES = ["", "Drama", "Comedy", "Action", "Sci-Fi", "Documentary"];
  var ANIME_GENRES = ["", "Action", "Adventure", "Fantasy", "Comedy", "Sci-Fi", "Drama"];
  var YEAR_OPTIONS = [{
    label: "All Years",
    value: ""
  }, {
    label: "2025",
    value: "2025"
  }, {
    label: "2024",
    value: "2024"
  }, {
    label: "2023",
    value: "2023"
  }, {
    label: "2020+",
    value: "2020"
  }];
  function BrowseView(props) {
    const {
      apiClient,
      mediaType,
      title,
      region,
      health,
      onSelectTitle,
      onPlayLiveChannel,
      onOpenSettings
    } = props;
    const [genre, setGenre] = d2("");
    const [year, setYear] = d2("");
    const [providerId, setProviderId] = d2("");
    const [showMoreFilters, setShowMoreFilters] = d2(false);
    const [page, setPage] = d2(1);
    const [items, setItems] = d2([]);
    const [liveGroups, setLiveGroups] = d2([]);
    const [liveChannels, setLiveChannels] = d2([]);
    const [selectedLiveGroup, setSelectedLiveGroup] = d2("");
    const [hasMore, setHasMore] = d2(false);
    const [loading, setLoading] = d2(false);
    const [error, setError] = d2(null);
    const loadBrowse = q2((targetPage, targetGenre, targetYear, targetProvider, targetLiveGroup = "") => {
      setLoading(true);
      setError(null);
      if (mediaType === "LIVE") {
        apiClient.getLiveChannelsV4(targetLiveGroup || void 0).then(res => {
          setLiveGroups(res.groups || []);
          setLiveChannels(res.channels || []);
          setItems([]);
          setHasMore(false);
          setLoading(false);
        }).catch(err => {
          setError(err instanceof Error ? err.message : String(err));
          setLoading(false);
        });
        return;
      }
      apiClient.browseV4({
        type: mediaType,
        genre: targetGenre,
        year: targetYear,
        providerId: targetProvider,
        page: targetPage,
        region
      }).then(res => {
        setItems(res.items || []);
        setPage(res.page || targetPage);
        setHasMore(Boolean(res.hasMore));
        setLoading(false);
      }).catch(err => {
        setError(err instanceof Error ? err.message : String(err));
        setLoading(false);
      });
    }, [apiClient, mediaType, region]);
    h2(() => {
      setGenre("");
      setYear("");
      setProviderId("");
      setSelectedLiveGroup("");
      setShowMoreFilters(false);
      setPage(1);
      loadBrowse(1, "", "", "", "");
    }, [mediaType, region, loadBrowse]);
    const enabledProviders = health && health.providers ? health.providers.filter(p3 => p3.enabled && String(p3.kind || "").toUpperCase() !== "METADATA") : [];
    const isLive = mediaType === "LIVE";
    const isAnime = mediaType === "ANIME";
    const isSeries = mediaType === "SERIES";
    const genreOptions = isAnime ? ANIME_GENRES : isSeries ? SERIES_GENRES : MOVIE_GENRES;
    const eyebrow = isLive ? "LIVE CHANNELS" : isAnime ? "ANIME HUB" : isSeries ? "SERIES COLLECTION" : "CINEMA CATALOG";
    const subtitle = isLive ? "Authorized live streams and broadcast channels from connected providers." : isAnime ? "Curated anime series, films, and seasonal releases across enabled providers." : isSeries ? "Serialized shows with season hierarchies, episode tracking, and resume progress." : "Feature films ranked for your Samsung 1080p playback profile.";
    return /* @__PURE__ */k("section", {
      id: "view-browse-" + mediaType.toLowerCase(),
      class: "view active browse-theme-" + mediaType.toLowerCase()
    }, /* @__PURE__ */k("header", {
      class: "view-header browse-header"
    }, /* @__PURE__ */k("div", {
      class: "header-row"
    }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "browse-eyebrow browse-eyebrow-" + mediaType.toLowerCase()
    }, eyebrow), /* @__PURE__ */k("h1", null, title), /* @__PURE__ */k("p", {
      class: "muted view-subtitle"
    }, subtitle)), /* @__PURE__ */k("div", {
      class: "header-actions-group"
    }, !isLive ? /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn" + (showMoreFilters ? " selected" : ""),
      onClick: () => setShowMoreFilters(prev => !prev)
    }, showMoreFilters ? "Hide Filters" : "Filters") : null, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: () => loadBrowse(page, genre, year, providerId, selectedLiveGroup)
    }, /* @__PURE__ */k(Icon, {
      name: "refresh",
      size: 18
    }), /* @__PURE__ */k("span", null, "Refresh")))), isLive && liveGroups.length > 0 ? /* @__PURE__ */k("div", {
      class: "filter-bar"
    }, /* @__PURE__ */k("div", {
      class: "chip-row",
      "aria-label": "Live channel categories"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn" + (selectedLiveGroup === "" ? " selected" : ""),
      onClick: () => {
        setSelectedLiveGroup("");
        loadBrowse(1, "", "", "", "");
      }
    }, "All Channels"), liveGroups.map(grp => /* @__PURE__ */k("button", {
      key: grp,
      type: "button",
      class: "focusable chip-btn" + (selectedLiveGroup === grp ? " selected" : ""),
      onClick: () => {
        setSelectedLiveGroup(grp);
        loadBrowse(1, "", "", "", grp);
      }
    }, grp)))) : null, !isLive ? /* @__PURE__ */k("div", {
      class: "filter-bar"
    }, /* @__PURE__ */k("div", {
      class: "chip-row",
      "aria-label": "Genre filter"
    }, genreOptions.map(g2 => /* @__PURE__ */k("button", {
      key: g2 || "all-genres",
      type: "button",
      class: "focusable chip-btn" + (genre === g2 ? " selected" : ""),
      onClick: () => {
        setGenre(g2);
        loadBrowse(1, g2, year, providerId);
      }
    }, g2 || "All Genres"))), showMoreFilters ? /* @__PURE__ */k("div", {
      class: "filter-drawer-panel"
    }, /* @__PURE__ */k("div", {
      class: "chip-row",
      "aria-label": "Year filter"
    }, YEAR_OPTIONS.map(y3 => /* @__PURE__ */k("button", {
      key: y3.label,
      type: "button",
      class: "focusable chip-btn chip-sm" + (year === y3.value ? " selected" : ""),
      onClick: () => {
        setYear(y3.value);
        loadBrowse(1, genre, y3.value, providerId);
      }
    }, y3.label))), enabledProviders.length > 1 ? /* @__PURE__ */k("div", {
      class: "chip-row",
      "aria-label": "Provider filter",
      style: {
        marginTop: "10px"
      }
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn chip-sm" + (providerId === "" ? " selected" : ""),
      onClick: () => {
        setProviderId("");
        loadBrowse(1, genre, year, "");
      }
    }, "All Sources"), enabledProviders.map(p3 => /* @__PURE__ */k("button", {
      key: p3.id,
      type: "button",
      class: "focusable chip-btn chip-sm" + (providerId === p3.id ? " selected" : ""),
      onClick: () => {
        setProviderId(p3.id);
        loadBrowse(1, genre, year, p3.id);
      }
    }, p3.name))) : null) : null) : null), /* @__PURE__ */k("div", {
      class: "scroll-area"
    }, error ? /* @__PURE__ */k("div", {
      class: "status-banner error-banner",
      role: "alert"
    }, /* @__PURE__ */k("div", {
      class: "status-banner-body"
    }, /* @__PURE__ */k("strong", null, "Failed to load ", title), /* @__PURE__ */k("p", {
      class: "muted"
    }, error)), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: () => loadBrowse(page, genre, year, providerId)
    }, "Retry"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onOpenSettings
    }, "Server Settings"))) : null, loading ? /* @__PURE__ */k("div", {
      class: "grid-area"
    }, [1, 2, 3, 4, 5, 6].map(n2 => /* @__PURE__ */k("div", {
      key: n2,
      class: "skeleton-card"
    }, /* @__PURE__ */k("div", {
      class: "skeleton-poster skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line short skeleton-shimmer"
    })))) : null, !loading && !error && (isLive && liveChannels.length === 0 || !isLive && items.length === 0) ? /* @__PURE__ */k("div", {
      class: "empty-state-card empty-state-rich"
    }, /* @__PURE__ */k("div", {
      class: "empty-icon-circle",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: isLive ? "live" : isAnime ? "anime" : isSeries ? "series" : "movies",
      size: 38
    })), /* @__PURE__ */k("h3", null, isLive ? "No live channels connected yet" : "No " + title.toLowerCase() + " found for these filters"), /* @__PURE__ */k("p", {
      class: "muted"
    }, isLive ? "Enable an authorized Live provider in the Companion Server Admin panel to stream live channels here." : "Try clearing filters or connect a personal media server (Jellyfin / Plex) in Settings to expand your catalog."), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, !isLive ? /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: () => {
        setGenre("");
        setYear("");
        setProviderId("");
        loadBrowse(1, "", "", "");
      }
    }, "Reset Filters") : null, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onOpenSettings
    }, "Server Settings"))) : null, !loading && !error && isLive && liveChannels.length > 0 ? /* @__PURE__ */k("div", {
      class: "live-channel-grid"
    }, liveChannels.map(ch => /* @__PURE__ */k("button", {
      key: ch.canonicalId,
      type: "button",
      class: "focusable live-channel-card",
      onClick: () => {
        if (onPlayLiveChannel) {
          onPlayLiveChannel(ch, liveChannels);
        } else {
          onSelectTitle(ch.canonicalId);
        }
      }
    }, /* @__PURE__ */k("div", {
      class: "live-channel-top"
    }, /* @__PURE__ */k("div", {
      class: "live-channel-logo-wrap"
    }, ch.logoUrl ? /* @__PURE__ */k("img", {
      src: ch.logoUrl,
      alt: ch.name,
      class: "live-channel-logo"
    }) : /* @__PURE__ */k(Icon, {
      name: "live",
      size: 24
    })), /* @__PURE__ */k("div", {
      class: "live-channel-meta"
    }, /* @__PURE__ */k("div", {
      class: "live-channel-badges"
    }, /* @__PURE__ */k("span", {
      class: "live-pill"
    }, "LIVE"), /* @__PURE__ */k("span", {
      class: "live-group-pill"
    }, ch.group)), /* @__PURE__ */k("div", {
      class: "live-channel-name"
    }, ch.name))), /* @__PURE__ */k("div", {
      class: "live-epg-block"
    }, ch.nowPlaying ? /* @__PURE__ */k("div", {
      class: "live-epg-now"
    }, /* @__PURE__ */k("span", {
      class: "live-epg-label"
    }, "NOW"), /* @__PURE__ */k("span", {
      class: "live-epg-title"
    }, ch.nowPlaying.title), /* @__PURE__ */k("span", {
      class: "live-epg-time"
    }, formatClockTime(ch.nowPlaying.startMs), " - ", formatClockTime(ch.nowPlaying.stopMs))) : /* @__PURE__ */k("div", {
      class: "live-epg-now muted"
    }, "Live Stream Ready"), ch.upNext ? /* @__PURE__ */k("div", {
      class: "live-epg-next muted"
    }, "Next: ", ch.upNext.title, " (", formatClockTime(ch.upNext.startMs), ")") : null)))) : null, !loading && !error && !isLive && items.length > 0 ? /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "grid-area"
    }, items.map(item => /* @__PURE__ */k(MediaCard, {
      key: item.canonicalId + ":" + item.id,
      item,
      apiClient,
      onSelect: onSelectTitle
    }))), /* @__PURE__ */k("div", {
      class: "pagination-bar"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      disabled: page <= 1,
      onClick: () => loadBrowse(page - 1, genre, year, providerId)
    }, "Previous"), /* @__PURE__ */k("span", {
      class: "pagination-label"
    }, "Page ", page), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      disabled: !hasMore,
      onClick: () => loadBrowse(page + 1, genre, year, providerId)
    }, "Next"))) : null));
  }

  // src/components/DetailsView.tsx
  function formatDuration(ms) {
    if (!ms || ms <= 0) return "";
    const totalMin = Math.round(ms / 6e4);
    if (totalMin < 60) return totalMin + "m";
    const hrs = Math.floor(totalMin / 60);
    const mins = totalMin % 60;
    return hrs + "h " + mins + "m";
  }
  function makeMonogram(title) {
    const words = (title || "?").trim().split(/\s+/).filter(Boolean);
    if (words.length >= 2) {
      return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
    }
    return (title || "?").trim().slice(0, 2).toUpperCase();
  }
  function CastCard(props) {
    const {
      member,
      apiClient
    } = props;
    const imgUrl = member.profileArtworkUrl ? apiClient.artworkUrl(member.profileArtworkUrl, null, 180) : "";
    const [imgErr, setImgErr] = d2(false);
    h2(() => {
      setImgErr(false);
    }, [imgUrl]);
    return /* @__PURE__ */k("div", {
      class: "cast-card cast-pill"
    }, /* @__PURE__ */k("div", {
      class: "cast-avatar-wrap"
    }, imgUrl && !imgErr ? /* @__PURE__ */k("img", {
      class: "cast-avatar-img",
      src: imgUrl,
      alt: member.name,
      onError: () => setImgErr(true)
    }) : /* @__PURE__ */k("div", {
      class: "cast-avatar-fallback",
      "aria-hidden": "true"
    }, makeMonogram(member.name))), /* @__PURE__ */k("div", {
      class: "cast-info"
    }, /* @__PURE__ */k("div", {
      class: "cast-name"
    }, member.name), member.character ? /* @__PURE__ */k("div", {
      class: "cast-character muted"
    }, "as ", member.character) : null));
  }
  function DetailsView(props) {
    const {
      apiClient,
      details,
      loading,
      error,
      onPlayTitle,
      onPlayEpisode,
      onOpenSourcePicker,
      onToggleWatchlist,
      onToggleWatched,
      onSelectTitle,
      onBack,
      onToast
    } = props;
    const [posterError, setPosterError] = d2(false);
    const [backdropError, setBackdropError] = d2(false);
    const [selectedSeason, setSelectedSeason] = d2(null);
    const [extraEpisodesBySeason, setExtraEpisodesBySeason] = d2({});
    const [loadingSeason, setLoadingSeason] = d2(null);
    const [collectionParts, setCollectionParts] = d2(null);
    const [loadingCollection, setLoadingCollection] = d2(false);
    const activeCanonicalIdRef = A2(details ? details.canonicalId : null);
    activeCanonicalIdRef.current = details ? details.canonicalId : null;
    const prevCanonicalIdRef = A2(null);
    h2(() => {
      const currentId = details ? details.canonicalId : null;
      const canonicalChanged = prevCanonicalIdRef.current !== currentId;
      prevCanonicalIdRef.current = currentId;
      setExtraEpisodesBySeason({});
      setLoadingSeason(null);
      const seasons = [];
      if (details) {
        if (details.seasonNumbers && details.seasonNumbers.length > 0) {
          for (let i3 = 0; i3 < details.seasonNumbers.length; i3++) {
            const s3 = details.seasonNumbers[i3];
            if (s3 > 0 && seasons.indexOf(s3) === -1) seasons.push(s3);
          }
        }
        if (details.episodes && details.episodes.length > 0) {
          for (let i3 = 0; i3 < details.episodes.length; i3++) {
            const s3 = details.episodes[i3].season;
            if (s3 != null && seasons.indexOf(s3) === -1) {
              seasons.push(s3);
            }
          }
        }
        seasons.sort((a3, b2) => a3 - b2);
      }
      if (canonicalChanged) {
        setPosterError(false);
        setBackdropError(false);
        setCollectionParts(null);
        setLoadingCollection(false);
        setSelectedSeason(seasons.length > 0 ? seasons[0] : null);
      } else if (!details) {
        setSelectedSeason(null);
      } else if (selectedSeason === null || seasons.indexOf(selectedSeason) === -1 || !details.episodes.some(ep => ep.season === selectedSeason)) {
        setSelectedSeason(seasons.length > 0 ? seasons[0] : null);
      }
    }, [details]);
    function handleSelectSeason(sNum) {
      setSelectedSeason(sNum);
      if (!details) return;
      if (loadingSeason === sNum) return;
      const alreadyInDetails = details.episodes.some(ep => ep.season === sNum);
      const alreadyCached = Boolean(extraEpisodesBySeason[sNum]);
      if (!alreadyInDetails && !alreadyCached) {
        const reqId = details.canonicalId;
        setLoadingSeason(sNum);
        apiClient.getTitleSeasonV4(reqId, sNum).then(eps => {
          if (activeCanonicalIdRef.current !== reqId) return;
          setExtraEpisodesBySeason(prev => {
            const next = {};
            for (const key in prev) {
              if (Object.prototype.hasOwnProperty.call(prev, key)) {
                next[key] = prev[key];
              }
            }
            next[sNum] = eps;
            return next;
          });
          setLoadingSeason(cur => cur === sNum ? null : cur);
        }).catch(() => {
          if (activeCanonicalIdRef.current !== reqId) return;
          setLoadingSeason(cur => cur === sNum ? null : cur);
        });
      }
    }
    if (loading) {
      return /* @__PURE__ */k("section", {
        id: "view-details",
        class: "view active"
      }, /* @__PURE__ */k("div", {
        id: "details-content",
        class: "scroll-area"
      }, /* @__PURE__ */k("div", {
        class: "skeleton-hero skeleton-shimmer"
      }), /* @__PURE__ */k("div", {
        class: "skeleton-section-title skeleton-shimmer"
      }), /* @__PURE__ */k("div", {
        class: "skeleton-line skeleton-shimmer"
      }), /* @__PURE__ */k("div", {
        class: "skeleton-line short skeleton-shimmer"
      })));
    }
    if (error || !details) {
      return /* @__PURE__ */k("section", {
        id: "view-details",
        class: "view active"
      }, /* @__PURE__ */k("div", {
        id: "details-content",
        class: "scroll-area"
      }, /* @__PURE__ */k("div", {
        class: "status-banner error-banner",
        role: "alert"
      }, /* @__PURE__ */k("div", {
        class: "status-banner-body"
      }, /* @__PURE__ */k("strong", null, "Unable to load title details"), /* @__PURE__ */k("p", {
        class: "muted"
      }, error || "Title not found")), /* @__PURE__ */k("div", {
        class: "status-banner-actions"
      }, /* @__PURE__ */k("button", {
        type: "button",
        class: "focusable secondary-btn btn-with-icon",
        onClick: onBack
      }, /* @__PURE__ */k(Icon, {
        name: "back",
        size: 18
      }), /* @__PURE__ */k("span", null, "Back"))))));
    }
    const posterUrl = apiClient.artworkUrl(details.posterArtworkUrl, details.posterArtworkToken, 400);
    const backdropUrl = apiClient.artworkUrl(details.backdropArtworkUrl || details.posterArtworkUrl, details.backdropArtworkToken || details.posterArtworkToken, 1280);
    const tagParts = [];
    if (details.year) tagParts.push(String(details.year));
    if (details.durationMs) tagParts.push(formatDuration(details.durationMs));
    if (details.voteAverage && details.voteAverage > 0) {
      tagParts.push("Rating " + details.voteAverage.toFixed(1));
    }
    const genreList = details.genres && details.genres.length > 0 ? details.genres : details.tags;
    if (genreList && genreList.length > 0) {
      for (let i3 = 0; i3 < Math.min(4, genreList.length); i3++) {
        tagParts.push(genreList[i3]);
      }
    }
    const hasSources = details.sources && details.sources.length > 0 || details.providers && details.providers.length > 0;
    const hasResume = details.resumePositionMs > 0;
    const rawAction = details.primaryAction || (hasResume ? "RESUME" : "PLAY");
    const isPlayable = rawAction === "PLAY" || rawAction === "RESUME" || rawAction === "CHOOSE_SOURCE" || hasSources && rawAction !== "UNAVAILABLE" && rawAction !== "TRAILER_ONLY";
    const isWatched = details.durationMs && details.durationMs > 0 && details.resumePositionMs >= details.durationMs * 0.9;
    const playLabel = !isPlayable ? "Unavailable" : rawAction === "RESUME" || hasResume ? "Resume" : "Play";
    const seasonNumbers = [];
    if (details.seasonNumbers && details.seasonNumbers.length > 0) {
      for (let i3 = 0; i3 < details.seasonNumbers.length; i3++) {
        const s3 = details.seasonNumbers[i3];
        if (s3 > 0 && seasonNumbers.indexOf(s3) === -1) {
          seasonNumbers.push(s3);
        }
      }
    }
    if (details.episodes && details.episodes.length > 0) {
      for (let i3 = 0; i3 < details.episodes.length; i3++) {
        const s3 = details.episodes[i3].season;
        if (s3 != null && seasonNumbers.indexOf(s3) === -1) {
          seasonNumbers.push(s3);
        }
      }
    }
    seasonNumbers.sort((a3, b2) => a3 - b2);
    const visibleEpisodes = selectedSeason !== null ? extraEpisodesBySeason[selectedSeason] || details.episodes.filter(ep => ep.season === selectedSeason) : details.episodes;
    const nextUp = details.nextUpEpisode || null;
    const nextUpPct = nextUp && nextUp.resumePositionMs > 0 && nextUp.durationMs && nextUp.durationMs > 0 ? Math.min(100, Math.round(nextUp.resumePositionMs / nextUp.durationMs * 100)) : 0;
    return /* @__PURE__ */k("section", {
      id: "view-details",
      class: "view active details-view-shell"
    }, backdropUrl && !backdropError ? /* @__PURE__ */k("div", {
      class: "details-backdrop-wrap",
      "aria-hidden": "true"
    }, /* @__PURE__ */k("img", {
      class: "details-backdrop-img",
      src: backdropUrl,
      alt: "",
      onError: () => setBackdropError(true)
    }), /* @__PURE__ */k("div", {
      class: "details-backdrop-scrim"
    })) : null, /* @__PURE__ */k("div", {
      id: "details-content",
      class: "scroll-area details-foreground"
    }, /* @__PURE__ */k("div", {
      class: "details-hero"
    }, posterUrl && !posterError ? /* @__PURE__ */k("img", {
      class: "details-poster",
      src: posterUrl,
      alt: details.title,
      onError: () => setPosterError(true)
    }) : /* @__PURE__ */k("div", {
      class: "details-poster details-poster-fallback"
    }, makeMonogram(details.title)), /* @__PURE__ */k("div", {
      class: "details-meta"
    }, /* @__PURE__ */k("div", {
      class: "browse-eyebrow details-eyebrow"
    }, details.mediaType || "TITLE", seasonNumbers.length > 0 ? " \u2022 " + seasonNumbers.length + (seasonNumbers.length === 1 ? " SEASON" : " SEASONS") : ""), /* @__PURE__ */k("h1", null, details.title), /* @__PURE__ */k("div", {
      class: "details-tags"
    }, tagParts.length > 0 ? tagParts.join(" \u2022 ") : details.mediaType), details.providers && details.providers.length > 0 ? /* @__PURE__ */k("div", {
      class: "chip-row details-provider-row"
    }, details.providers.map(p3 => /* @__PURE__ */k("span", {
      key: p3.id,
      class: "card-source-badge details-provider-badge"
    }, p3.name))) : null, /* @__PURE__ */k("p", {
      class: "details-plot"
    }, details.plot || "No description available."), /* @__PURE__ */k("div", {
      class: "details-actions"
    }, /* @__PURE__ */k("button", {
      id: "btn-details-play",
      type: "button",
      class: "focusable btn-with-icon " + (isPlayable ? "primary-btn" : "secondary-btn is-unavailable"),
      disabled: !isPlayable,
      onClick: () => {
        if (isPlayable) onPlayTitle(details);
      }
    }, /* @__PURE__ */k(Icon, {
      name: "play",
      size: 18
    }), /* @__PURE__ */k("span", null, playLabel)), /* @__PURE__ */k("button", {
      id: "btn-choose-source",
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: () => onOpenSourcePicker(details)
    }, /* @__PURE__ */k(Icon, {
      name: "layers",
      size: 18
    }), /* @__PURE__ */k("span", null, "Choose Source")), /* @__PURE__ */k("button", {
      id: "btn-toggle-watchlist",
      type: "button",
      class: "focusable secondary-btn btn-with-icon" + (details.inWatchlist ? " selected" : ""),
      onClick: () => onToggleWatchlist(details)
    }, /* @__PURE__ */k(Icon, {
      name: details.inWatchlist ? "check" : "bookmark",
      size: 18
    }), /* @__PURE__ */k("span", null, details.inWatchlist ? "In My List" : "My List")), /* @__PURE__ */k("button", {
      id: "btn-toggle-watched",
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: () => onToggleWatched(details, !isWatched)
    }, /* @__PURE__ */k(Icon, {
      name: "check",
      size: 18
    }), /* @__PURE__ */k("span", null, isWatched ? "Mark Unwatched" : "Mark Watched")), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: onBack
    }, /* @__PURE__ */k(Icon, {
      name: "back",
      size: 18
    }), /* @__PURE__ */k("span", null, "Back"))))), nextUp ? /* @__PURE__ */k("div", {
      class: "section-block"
    }, /* @__PURE__ */k("div", {
      class: "next-up-card"
    }, /* @__PURE__ */k("div", {
      class: "next-up-body"
    }, /* @__PURE__ */k("div", {
      class: "next-up-eyebrow"
    }, "NEXT UP"), /* @__PURE__ */k("div", {
      class: "next-up-title"
    }, nextUp.season != null ? "S" + nextUp.season + " " : "", nextUp.episode != null ? "E" + nextUp.episode + " \u2014 " : "", nextUp.title), nextUp.overview ? /* @__PURE__ */k("p", {
      class: "next-up-overview muted"
    }, nextUp.overview) : null, nextUpPct > 0 ? /* @__PURE__ */k("div", {
      class: "next-up-progress-wrap"
    }, /* @__PURE__ */k("div", {
      class: "next-up-progress-track"
    }, /* @__PURE__ */k("div", {
      class: "next-up-progress-fill",
      style: {
        width: nextUpPct + "%"
      }
    })), /* @__PURE__ */k("span", {
      class: "next-up-pct"
    }, nextUpPct, "% watched")) : null), /* @__PURE__ */k("button", {
      id: "btn-next-up-play",
      type: "button",
      class: "focusable primary-btn btn-with-icon",
      onClick: () => onPlayEpisode(details, nextUp)
    }, /* @__PURE__ */k(Icon, {
      name: "play",
      size: 18
    }), /* @__PURE__ */k("span", null, nextUpPct > 0 ? "Resume Episode" : "Play Episode")))) : null, details.episodes && details.episodes.length > 0 || seasonNumbers.length > 0 ? /* @__PURE__ */k("div", {
      class: "section-block"
    }, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Seasons & Episodes"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, visibleEpisodes.length, " episodes")), seasonNumbers.length > 1 ? /* @__PURE__ */k("div", {
      class: "chip-row details-season-tabs",
      "aria-label": "Seasons"
    }, seasonNumbers.map(sNum => /* @__PURE__ */k("button", {
      key: sNum,
      type: "button",
      class: "focusable chip-btn" + (selectedSeason === sNum ? " selected" : ""),
      onClick: () => handleSelectSeason(sNum)
    }, "Season ", sNum))) : null, loadingSeason !== null ? /* @__PURE__ */k("div", {
      class: "episode-loading-hint muted"
    }, "Loading Season ", loadingSeason, "...") : null, /* @__PURE__ */k("div", {
      class: "episode-list"
    }, visibleEpisodes.map((ep, idx) => {
      const epNumLabel = ep.episode != null ? "E" + (ep.episode < 10 ? "0" + ep.episode : ep.episode) : String(idx + 1);
      let titleLabel = "";
      if (ep.season != null) titleLabel += "S" + ep.season + " ";
      if (ep.episode != null) titleLabel += "E" + ep.episode + " - ";
      titleLabel += ep.title || "Episode";
      const epPct = ep.resumePositionMs > 0 && ep.durationMs && ep.durationMs > 0 ? Math.min(100, Math.round(ep.resumePositionMs / ep.durationMs * 100)) : 0;
      const epCompleted = Boolean(ep.completed) || epPct >= 90;
      return /* @__PURE__ */k("button", {
        key: ep.id,
        type: "button",
        class: "episode-btn focusable",
        onClick: () => onPlayEpisode(details, ep)
      }, /* @__PURE__ */k("div", {
        class: "episode-num-badge"
      }, epNumLabel), /* @__PURE__ */k("div", {
        class: "episode-main"
      }, /* @__PURE__ */k("span", {
        class: "episode-title-text"
      }, titleLabel), ep.overview ? /* @__PURE__ */k("span", {
        class: "episode-overview"
      }, ep.overview) : null, epPct > 0 && !epCompleted ? /* @__PURE__ */k("div", {
        class: "episode-progress-track"
      }, /* @__PURE__ */k("div", {
        class: "episode-progress-fill",
        style: {
          width: epPct + "%"
        }
      })) : null), /* @__PURE__ */k("span", {
        class: "episode-meta" + (epCompleted ? " is-watched" : "")
      }, epCompleted ? "Watched" : epPct > 0 ? epPct + "% watched" : formatDuration(ep.durationMs)));
    }))) : null, details.trailers && details.trailers.length > 0 ? /* @__PURE__ */k("div", {
      class: "section-block"
    }, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Trailers & Clips"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, details.trailers.length, " clips")), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, details.trailers.slice(0, 6).map(tr => /* @__PURE__ */k("button", {
      key: tr.id,
      type: "button",
      class: "focusable chip-btn btn-with-icon",
      onClick: () => {
        if (!tr.externalUrl) return;
        let opened = false;
        if (typeof window !== "undefined" && typeof window.open === "function") {
          try {
            const win = window.open(tr.externalUrl, "_blank");
            opened = Boolean(win);
          } catch (e3) {
            opened = false;
          }
        }
        if (!opened && onToast) {
          onToast("External trailer: " + tr.externalUrl);
        }
      }
    }, /* @__PURE__ */k(Icon, {
      name: "film",
      size: 16
    }), /* @__PURE__ */k("span", null, "[", tr.assetType, "] ", tr.name, " (", tr.site, ")"))))) : null, details.cast && details.cast.length > 0 ? /* @__PURE__ */k("div", {
      class: "section-block"
    }, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Cast"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, Math.min(10, details.cast.length), " billed")), /* @__PURE__ */k("div", {
      class: "cast-row"
    }, details.cast.slice(0, 10).map(c3 => /* @__PURE__ */k(CastCard, {
      key: c3.name + ":" + (c3.character || ""),
      member: c3,
      apiClient
    })))) : null, details.collectionId && (collectionParts === null || loadingCollection || collectionParts.length > 0) ? /* @__PURE__ */k("div", {
      class: "section-block"
    }, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Collection: ", details.collectionName || "Franchise"), collectionParts ? /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, collectionParts.length, " titles") : null), collectionParts === null ? /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      disabled: loadingCollection,
      onClick: () => {
        if (!details.collectionId || loadingCollection) return;
        const reqId = details.canonicalId;
        setLoadingCollection(true);
        apiClient.getCollectionDetailsV4(details.collectionId).then(col => {
          if (activeCanonicalIdRef.current !== reqId) return;
          setCollectionParts(col && col.parts ? col.parts : []);
          setLoadingCollection(false);
        }).catch(() => {
          if (activeCanonicalIdRef.current !== reqId) return;
          setCollectionParts([]);
          setLoadingCollection(false);
        });
      }
    }, /* @__PURE__ */k(Icon, {
      name: "compass",
      size: 18
    }), /* @__PURE__ */k("span", null, loadingCollection ? "Loading Collection..." : "Explore Collection")) : collectionParts.length > 0 ? /* @__PURE__ */k("div", {
      class: "card-row"
    }, collectionParts.map(part => /* @__PURE__ */k(MediaCard, {
      key: part.canonicalId,
      item: part,
      apiClient,
      onSelect: onSelectTitle
    }))) : null) : null, details.similar && details.similar.length > 0 ? /* @__PURE__ */k("div", {
      class: "section-block"
    }, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "More Like This"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, Math.min(12, details.similar.length), " titles")), /* @__PURE__ */k("div", {
      class: "card-row"
    }, details.similar.slice(0, 12).map(sim => /* @__PURE__ */k(MediaCard, {
      key: sim.canonicalId + ":" + sim.id,
      item: sim,
      apiClient,
      onSelect: onSelectTitle
    })))) : null, details.attribution ? /* @__PURE__ */k("p", {
      class: "muted details-attribution"
    }, details.attribution) : null));
  }

  // src/components/HomeView.tsx
  function HomeView(props) {
    const {
      apiClient,
      homeData,
      loading,
      error,
      onSelectTitle,
      onPlayHero,
      onRefresh,
      onOpenSettings
    } = props;
    const hero = homeData ? homeData.hero : null;
    const heroArt = hero ? apiClient.artworkUrl(hero.backdropArtworkUrl || hero.posterArtworkUrl, hero.backdropArtworkToken || hero.posterArtworkToken, 1280) : "";
    const [heroImgError, setHeroImgError] = d2(false);
    h2(() => {
      setHeroImgError(false);
    }, [heroArt]);
    const populatedSections = homeData && homeData.sections ? homeData.sections.filter(sec => sec.items && sec.items.length > 0) : [];
    return /* @__PURE__ */k("section", {
      id: "view-home",
      class: "view active"
    }, /* @__PURE__ */k("header", {
      class: "view-header"
    }, /* @__PURE__ */k("div", {
      class: "header-row"
    }, /* @__PURE__ */k("div", {
      class: "header-title-group"
    }, /* @__PURE__ */k("h1", null, "Discover"), homeData && homeData.partialResults ? /* @__PURE__ */k("span", {
      id: "home-partial-badge",
      class: "partial-badge",
      title: homeData.providerWarnings && homeData.providerWarnings.length > 0 ? homeData.providerWarnings.map(w3 => w3.providerId + ": " + w3.message).join("; ") : "Some providers did not respond in time"
    }, "Partial catalog (some sources timed out)") : null), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: onRefresh
    }, /* @__PURE__ */k(Icon, {
      name: "refresh",
      size: 18
    }), /* @__PURE__ */k("span", null, loading ? "Refreshing..." : "Refresh")))), /* @__PURE__ */k("div", {
      id: "home-sections",
      class: "scroll-area"
    }, error ? /* @__PURE__ */k("div", {
      id: "home-error-banner",
      class: "status-banner error-banner",
      role: "alert"
    }, /* @__PURE__ */k("div", {
      class: "status-banner-body"
    }, /* @__PURE__ */k("strong", null, "Unable to load catalog"), /* @__PURE__ */k("p", {
      class: "muted"
    }, error)), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: onRefresh
    }, "Retry"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onOpenSettings
    }, "Server Settings"))) : null, loading && !homeData ? /* @__PURE__ */k("div", {
      id: "home-skeletons",
      class: "skeleton-container",
      "aria-label": "Loading home"
    }, /* @__PURE__ */k("div", {
      class: "skeleton-hero skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-section-title skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "card-row"
    }, [1, 2, 3, 4, 5, 6].map(n2 => /* @__PURE__ */k("div", {
      key: n2,
      class: "skeleton-card"
    }, /* @__PURE__ */k("div", {
      class: "skeleton-poster skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line short skeleton-shimmer"
    }))))) : null, hero ? /* @__PURE__ */k("div", {
      class: "hero-banner"
    }, heroArt && !heroImgError ? /* @__PURE__ */k("img", {
      class: "hero-art",
      src: heroArt,
      alt: hero.title,
      onError: () => setHeroImgError(true)
    }) : /* @__PURE__ */k("div", {
      class: "hero-art-fallback"
    }), /* @__PURE__ */k("div", {
      class: "hero-scrim"
    }, /* @__PURE__ */k("div", {
      class: "hero-badge"
    }, "FEATURED \u2022 ", hero.mediaType), /* @__PURE__ */k("h2", {
      class: "hero-title"
    }, hero.title), /* @__PURE__ */k("div", {
      class: "hero-meta"
    }, /* @__PURE__ */k("span", null, hero.providerNames && hero.providerNames.length > 0 ? hero.providerNames.join(", ") : hero.providerId), hero.year ? /* @__PURE__ */k("span", null, " \u2022 ", hero.year) : null), /* @__PURE__ */k("div", {
      class: "hero-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn btn-with-icon",
      onClick: () => onPlayHero(hero.id || hero.canonicalId)
    }, /* @__PURE__ */k(Icon, {
      name: "play",
      size: 18
    }), /* @__PURE__ */k("span", null, hero.resumePositionMs && hero.resumePositionMs > 0 ? "Resume" : "Play Now")), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: () => onSelectTitle(hero.id || hero.canonicalId)
    }, /* @__PURE__ */k(Icon, {
      name: "info",
      size: 18
    }), /* @__PURE__ */k("span", null, "More Info"))))) : null, populatedSections.length > 0 ? populatedSections.map(sec => /* @__PURE__ */k("div", {
      key: sec.id,
      class: "section-block",
      "data-section-id": sec.id
    }, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, sec.title), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, sec.items.length, " titles")), /* @__PURE__ */k("div", {
      class: "card-row"
    }, sec.items.map(item => /* @__PURE__ */k(MediaCard, {
      key: item.canonicalId + ":" + item.id,
      item,
      apiClient,
      onSelect: onSelectTitle
    }))))) : !loading && !error ? /* @__PURE__ */k("div", {
      class: "empty-state-card empty-state-rich"
    }, /* @__PURE__ */k("div", {
      class: "empty-icon-circle",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "compass",
      size: 38
    })), /* @__PURE__ */k("h3", null, "Connect a source to populate Home"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Check your Companion Server URL or configure Jellyfin, Plex, or reviewed providers in Settings."), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: onRefresh
    }, "Retry"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onOpenSettings
    }, "Server Settings"))) : null));
  }

  // src/components/LibraryView.tsx
  function LibraryView(props) {
    const {
      apiClient,
      onSelectTitle,
      onOpenSettings,
      onToast
    } = props;
    const [collections, setCollections] = d2([]);
    const [items, setItems] = d2([]);
    const [selectedLibrary, setSelectedLibrary] = d2("");
    const [typeFilter, setTypeFilter] = d2("");
    const [unwatchedOnly, setUnwatchedOnly] = d2(false);
    const [loading, setLoading] = d2(false);
    const [syncing, setSyncing] = d2(false);
    const [syncSummary, setSyncSummary] = d2("");
    const [error, setError] = d2(null);
    const loadLibrary = q2((provFilter, tFilter, unwatched) => {
      setLoading(true);
      setError(null);
      apiClient.getLibraryV4({
        providerId: provFilter || void 0,
        type: tFilter || void 0,
        unwatchedOnly: unwatched
      }).then(res => {
        setCollections(res.collections || []);
        setItems(res.items || []);
        setLoading(false);
      }).catch(err => {
        setError(err instanceof Error ? err.message : String(err));
        setLoading(false);
      });
    }, [apiClient]);
    h2(() => {
      loadLibrary("", "", false);
    }, [loadLibrary]);
    function handleSyncNow() {
      setSyncing(true);
      setSyncSummary("");
      apiClient.syncLibraryV4().then(res => {
        const msg = "Synced " + res.syncedCount + " items (" + res.mappedCount + " matched) in " + res.durationMs + "ms";
        setSyncSummary(msg);
        onToast("Library sync complete");
        setSyncing(false);
        loadLibrary(selectedLibrary, typeFilter, unwatchedOnly);
      }).catch(err => {
        const msg = err instanceof Error ? err.message : String(err);
        onToast("Sync failed: " + msg);
        setSyncing(false);
      });
    }
    return /* @__PURE__ */k("section", {
      id: "view-library",
      class: "view active"
    }, /* @__PURE__ */k("header", {
      class: "view-header"
    }, /* @__PURE__ */k("div", {
      class: "header-row"
    }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("h1", null, "Personal Library"), syncSummary ? /* @__PURE__ */k("div", {
      class: "muted"
    }, syncSummary) : null), /* @__PURE__ */k("button", {
      id: "btn-library-sync",
      type: "button",
      class: "focusable primary-btn",
      disabled: syncing,
      onClick: handleSyncNow
    }, syncing ? "Syncing..." : "Sync Now")), /* @__PURE__ */k("div", {
      class: "filter-bar"
    }, collections.length > 0 ? /* @__PURE__ */k("div", {
      class: "chip-row",
      "aria-label": "Libraries"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn" + (selectedLibrary === "" ? " selected" : ""),
      onClick: () => {
        setSelectedLibrary("");
        loadLibrary("", typeFilter, unwatchedOnly);
      }
    }, "All Libraries"), collections.map(col => /* @__PURE__ */k("button", {
      key: col.id,
      type: "button",
      class: "focusable chip-btn" + (selectedLibrary === col.providerId ? " selected" : ""),
      onClick: () => {
        const nextProv = col.providerId || "";
        setSelectedLibrary(nextProv);
        loadLibrary(nextProv, typeFilter, unwatchedOnly);
      }
    }, col.name, col.itemCount != null ? " (" + col.itemCount + ")" : ""))) : null, /* @__PURE__ */k("div", {
      class: "chip-row",
      "aria-label": "Library filters"
    }, [{
      label: "All Types",
      value: ""
    }, {
      label: "Movies",
      value: "MOVIE"
    }, {
      label: "Series",
      value: "SERIES"
    }].map(t3 => /* @__PURE__ */k("button", {
      key: t3.label,
      type: "button",
      class: "focusable chip-btn" + (typeFilter === t3.value ? " selected" : ""),
      onClick: () => {
        setTypeFilter(t3.value);
        loadLibrary(selectedLibrary, t3.value, unwatchedOnly);
      }
    }, t3.label)), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn" + (unwatchedOnly ? " selected" : ""),
      onClick: () => {
        const next = !unwatchedOnly;
        setUnwatchedOnly(next);
        loadLibrary(selectedLibrary, typeFilter, next);
      }
    }, unwatchedOnly ? "Unwatched Only \u2713" : "Unwatched Only")))), /* @__PURE__ */k("div", {
      id: "library-results",
      class: "scroll-area"
    }, error ? /* @__PURE__ */k("div", {
      class: "status-banner error-banner",
      role: "alert"
    }, /* @__PURE__ */k("div", {
      class: "status-banner-body"
    }, /* @__PURE__ */k("strong", null, "Failed to load personal library"), /* @__PURE__ */k("p", {
      class: "muted"
    }, error)), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: () => loadLibrary(selectedLibrary, typeFilter, unwatchedOnly)
    }, "Retry"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onOpenSettings
    }, "Server Settings"))) : null, loading ? /* @__PURE__ */k("div", {
      class: "grid-area"
    }, [1, 2, 3, 4, 5, 6].map(n2 => /* @__PURE__ */k("div", {
      key: n2,
      class: "skeleton-card"
    }, /* @__PURE__ */k("div", {
      class: "skeleton-poster skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line short skeleton-shimmer"
    })))) : null, !loading && !error && items.length === 0 ? /* @__PURE__ */k("div", {
      class: "empty-state-card empty-state-rich"
    }, /* @__PURE__ */k("div", {
      class: "empty-icon-circle",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "server",
      size: 38
    })), /* @__PURE__ */k("h3", null, "No personal library items yet"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Connect Jellyfin or Plex in the Companion Server Admin panel and select Sync Now to bring your personal media collection here."), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: handleSyncNow
    }, "Sync Now"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onOpenSettings
    }, "Server Settings"))) : null, !loading && !error && items.length > 0 ? /* @__PURE__ */k("div", {
      class: "grid-area"
    }, items.map(item => /* @__PURE__ */k(MediaCard, {
      key: item.canonicalId + ":" + item.id,
      item,
      apiClient,
      onSelect: onSelectTitle
    }))) : null));
  }

  // src/components/PlayerOverlay.tsx
  function formatMs(ms) {
    if (!ms || isNaN(ms) || ms < 0) return "00:00";
    const totalSec = Math.floor(ms / 1e3);
    const hrs = Math.floor(totalSec / 3600);
    const min = Math.floor(totalSec % 3600 / 60);
    const sec = totalSec % 60;
    const mm = (min < 10 ? "0" : "") + min;
    const ss = (sec < 10 ? "0" : "") + sec;
    return hrs > 0 ? hrs + ":" + mm + ":" + ss : mm + ":" + ss;
  }
  function formatSourceSummary(s3) {
    const parts = [s3.label];
    if (s3.height) parts.push(s3.height + "p");
    if (s3.container) parts.push(s3.container);
    if (s3.videoCodec) parts.push(s3.videoCodec.toUpperCase());
    if (s3.audioCodec) parts.push(s3.audioCodec.toUpperCase());
    return parts.join(" \u2022 ");
  }
  function PlayerOverlay(props) {
    const {
      snapshot,
      hudVisible,
      activeDrawer,
      onSetDrawer,
      onTogglePlayPause,
      onSeekRelative,
      onSelectAudioTrack,
      onSelectSubtitleTrack,
      onAdjustSubtitleOffset,
      onResetSubtitleOffset,
      onUpdateSubtitleAppearance,
      onSwitchSource,
      onRetryPlayback,
      onChooseSourceFromError,
      onPlayNextEpisode,
      onZapChannel,
      onClose,
      onUserActivity,
      onBindVideoRef,
      onBindSubtitleRef
    } = props;
    const videoRef = A2(null);
    const subtitleRef = A2(null);
    h2(() => {
      onBindVideoRef(videoRef.current);
    }, [onBindVideoRef]);
    h2(() => {
      onBindSubtitleRef(subtitleRef.current);
    }, [onBindSubtitleRef]);
    const pct = snapshot.durationMs > 0 ? Math.min(100, Math.max(0, snapshot.currentMs / snapshot.durationMs * 100)) : 0;
    const activeSub = snapshot.subtitles.find(s3 => s3.trackId === snapshot.activeSubtitleId);
    const allAudio = snapshot.allAudioTracks || snapshot.audioTracks;
    const activeAudio = allAudio.find(a3 => a3.index === snapshot.activeAudioIndex);
    const isPlaying = snapshot.state === "PLAYING";
    const allSources = [];
    if (snapshot.selectedSource) allSources.push(snapshot.selectedSource);
    if (snapshot.alternativeSources && snapshot.alternativeSources.length > 0) {
      for (let i3 = 0; i3 < snapshot.alternativeSources.length; i3++) {
        allSources.push(snapshot.alternativeSources[i3]);
      }
    }
    const appearance = snapshot.subtitleAppearance || {
      fontSize: "medium",
      color: "#FFFFFF",
      background: "translucent",
      defaultDelayMs: 0
    };
    const showHud = hudVisible || Boolean(snapshot.errorMessage) || activeDrawer !== null;
    return /* @__PURE__ */k("div", {
      id: "player-overlay",
      class: "player-overlay" + (snapshot.open ? "" : " hidden"),
      onMouseMove: onUserActivity,
      onClick: onUserActivity
    }, /* @__PURE__ */k("object", {
      id: "av-player",
      type: "application/avplayer",
      class: "video-surface" + (snapshot.open && snapshot.usingAvPlay ? "" : " hidden")
    }), /* @__PURE__ */k("video", {
      id: "html-player",
      ref: videoRef,
      class: "video-surface" + (snapshot.open && !snapshot.usingAvPlay ? "" : " hidden"),
      playsInline: true
    }), /* @__PURE__ */k("div", {
      id: "subtitle-overlay",
      ref: subtitleRef,
      class: "subtitle-overlay" + (snapshot.open ? "" : " hidden")
    }), snapshot.errorMessage ? /* @__PURE__ */k("div", {
      id: "player-error-recovery",
      class: "player-error-modal",
      role: "alert"
    }, /* @__PURE__ */k("div", {
      class: "player-error-box"
    }, /* @__PURE__ */k("div", {
      class: "player-error-header"
    }, /* @__PURE__ */k("div", {
      class: "player-error-icon",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "alert",
      size: 28
    })), /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "browse-eyebrow player-error-eyebrow"
    }, "PLAYBACK INTERRUPTED"), /* @__PURE__ */k("h2", null, "Playback Could Not Start"))), /* @__PURE__ */k("p", {
      class: "player-error-message"
    }, snapshot.errorMessage), snapshot.errorDetails && snapshot.errorDetails.length > 0 ? /* @__PURE__ */k("ul", {
      class: "player-error-details"
    }, snapshot.errorDetails.slice(0, 4).map((d3, idx) => /* @__PURE__ */k("li", {
      key: idx
    }, d3))) : null, /* @__PURE__ */k("div", {
      class: "player-error-actions"
    }, /* @__PURE__ */k("button", {
      id: "btn-error-retry",
      type: "button",
      class: "focusable primary-btn btn-with-icon",
      onClick: onRetryPlayback
    }, /* @__PURE__ */k(Icon, {
      name: "refresh",
      size: 18
    }), /* @__PURE__ */k("span", null, "Retry")), /* @__PURE__ */k("button", {
      id: "btn-error-choose-source",
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: onChooseSourceFromError
    }, /* @__PURE__ */k(Icon, {
      name: "layers",
      size: 18
    }), /* @__PURE__ */k("span", null, "Choose Another Source")), /* @__PURE__ */k("button", {
      id: "btn-error-back",
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: onClose
    }, /* @__PURE__ */k(Icon, {
      name: "back",
      size: 18
    }), /* @__PURE__ */k("span", null, "Back to Details"))))) : null, /* @__PURE__ */k("div", {
      id: "player-hud",
      class: "player-hud" + (showHud ? "" : " hidden")
    }, /* @__PURE__ */k("div", {
      class: "hud-top"
    }, /* @__PURE__ */k("div", {
      class: "hud-top-bar"
    }, /* @__PURE__ */k("div", {
      class: "hud-title-block"
    }, /* @__PURE__ */k("div", {
      id: "player-title",
      class: "player-title"
    }, snapshot.title || "Playing"), /* @__PURE__ */k("div", {
      class: "hud-source-row"
    }, /* @__PURE__ */k("div", {
      id: "player-source",
      class: "player-source"
    }, snapshot.sourceLabel), snapshot.buffering ? /* @__PURE__ */k("span", {
      class: "hud-buffering-pill"
    }, "Buffering") : null)), /* @__PURE__ */k("button", {
      id: "btn-back-player-top",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: onClose
    }, /* @__PURE__ */k(Icon, {
      name: "back",
      size: 16
    }), /* @__PURE__ */k("span", null, "Back")))), activeDrawer ? /* @__PURE__ */k("div", {
      id: "player-drawer",
      class: "player-drawer",
      role: "dialog",
      "aria-label": "Player Settings"
    }, /* @__PURE__ */k("div", {
      class: "header-row player-drawer-header"
    }, /* @__PURE__ */k("div", {
      class: "player-drawer-title"
    }, /* @__PURE__ */k(Icon, {
      name: activeDrawer === "audio" ? "audio" : activeDrawer === "subtitles" ? "subtitles" : "layers",
      size: 20
    }), /* @__PURE__ */k("h3", null, activeDrawer === "audio" ? "Audio Track" : activeDrawer === "subtitles" ? "Subtitles & Appearance" : "Switch Stream Source")), /* @__PURE__ */k("button", {
      id: "btn-close-drawer",
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: () => onSetDrawer(null)
    }, /* @__PURE__ */k(Icon, {
      name: "check",
      size: 16
    }), /* @__PURE__ */k("span", null, "Done"))), activeDrawer === "audio" ? /* @__PURE__ */k("div", {
      class: "drawer-list"
    }, allAudio.length === 0 ? /* @__PURE__ */k("p", {
      class: "muted"
    }, "No alternate audio tracks reported for this stream.") : allAudio.map(track => {
      const isSelected = track.index === snapshot.activeAudioIndex;
      return /* @__PURE__ */k("button", {
        key: track.trackId + ":" + track.index,
        type: "button",
        class: "focusable drawer-item-btn" + (isSelected ? " selected" : "") + (!track.supported ? " is-unavailable" : ""),
        disabled: !track.supported,
        onClick: () => onSelectAudioTrack(track.index)
      }, /* @__PURE__ */k("span", null, track.label, track.codec ? " (" + track.codec.toUpperCase() + ")" : ""), /* @__PURE__ */k("span", {
        class: !track.supported ? "badge-warn" : isSelected ? "badge-ok" : "muted"
      }, !track.supported ? "Unsupported" : isSelected ? "Active" : "Select"));
    })) : null, activeDrawer === "subtitles" ? /* @__PURE__ */k("div", {
      class: "drawer-subs-panel"
    }, /* @__PURE__ */k("div", {
      class: "drawer-list drawer-subs-list"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable drawer-item-btn" + (!snapshot.activeSubtitleId ? " selected" : ""),
      onClick: () => onSelectSubtitleTrack(null)
    }, /* @__PURE__ */k("span", null, "Off"), /* @__PURE__ */k("span", {
      class: !snapshot.activeSubtitleId ? "badge-ok" : "muted"
    }, !snapshot.activeSubtitleId ? "Active" : "Select")), snapshot.subtitles.map(sub => {
      const isSelected = sub.trackId === snapshot.activeSubtitleId;
      return /* @__PURE__ */k("button", {
        key: sub.trackId,
        type: "button",
        class: "focusable drawer-item-btn" + (isSelected ? " selected" : ""),
        onClick: () => onSelectSubtitleTrack(sub.trackId)
      }, /* @__PURE__ */k("span", null, sub.label, " (", sub.lang.toUpperCase(), " \u2022 ", sub.format.toUpperCase(), ")"), /* @__PURE__ */k("span", {
        class: isSelected ? "badge-ok" : "muted"
      }, isSelected ? "Active" : "Select"));
    })), /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Subtitle Sync Offset:", " ", /* @__PURE__ */k("strong", null, snapshot.subtitleOffsetMs >= 0 ? "+" : "", snapshot.subtitleOffsetMs, "ms")), /* @__PURE__ */k("div", {
      class: "chip-row drawer-chip-group"
    }, /* @__PURE__ */k("button", {
      id: "btn-sub-delay-minus",
      type: "button",
      class: "focusable chip-btn",
      onClick: () => onAdjustSubtitleOffset(-250)
    }, "-250ms"), /* @__PURE__ */k("button", {
      id: "btn-sub-delay-reset",
      type: "button",
      class: "focusable chip-btn",
      onClick: onResetSubtitleOffset
    }, "Reset"), /* @__PURE__ */k("button", {
      id: "btn-sub-delay-plus",
      type: "button",
      class: "focusable chip-btn",
      onClick: () => onAdjustSubtitleOffset(250)
    }, "+250ms")), /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Size & Background"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, ["small", "medium", "large"].map(sz => /* @__PURE__ */k("button", {
      key: sz,
      type: "button",
      class: "focusable chip-btn" + (appearance.fontSize === sz ? " selected" : ""),
      onClick: () => onUpdateSubtitleAppearance({
        ...appearance,
        fontSize: sz
      })
    }, sz.charAt(0).toUpperCase() + sz.slice(1))), ["none", "translucent", "solid"].map(bg => /* @__PURE__ */k("button", {
      key: bg,
      type: "button",
      class: "focusable chip-btn" + (appearance.background === bg ? " selected" : ""),
      onClick: () => onUpdateSubtitleAppearance({
        ...appearance,
        background: bg
      })
    }, "Bg: ", bg)))) : null, activeDrawer === "sources" ? /* @__PURE__ */k("div", {
      class: "drawer-list"
    }, allSources.length === 0 ? /* @__PURE__ */k("p", {
      class: "muted"
    }, "No alternative sources reported for this playback session.") : allSources.map(src => {
      const isCurrent = snapshot.selectedSource && snapshot.selectedSource.sourceId === src.sourceId;
      return /* @__PURE__ */k("button", {
        key: src.sourceId,
        type: "button",
        class: "focusable drawer-item-btn" + (isCurrent ? " selected" : ""),
        onClick: () => {
          onSetDrawer(null);
          onSwitchSource(src);
        }
      }, /* @__PURE__ */k("span", null, formatSourceSummary(src)), /* @__PURE__ */k("span", {
        class: isCurrent ? "badge-ok" : "muted"
      }, isCurrent ? "Active" : "Switch"));
    })) : null) : null, /* @__PURE__ */k("div", {
      class: "hud-bottom"
    }, /* @__PURE__ */k("div", {
      class: "hud-bottom-dock"
    }, /* @__PURE__ */k("div", {
      class: "progress-track"
    }, /* @__PURE__ */k("div", {
      id: "progress-fill",
      class: "progress-fill",
      style: {
        width: pct + "%"
      }
    })), /* @__PURE__ */k("div", {
      class: "hud-controls"
    }, /* @__PURE__ */k("button", {
      id: "btn-rw",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: () => onSeekRelative(-15e3)
    }, /* @__PURE__ */k(Icon, {
      name: "rewind",
      size: 16
    }), /* @__PURE__ */k("span", null, "-15s")), /* @__PURE__ */k("button", {
      id: "btn-playpause",
      type: "button",
      class: "focusable hud-btn primary-hud-btn btn-with-icon",
      onClick: onTogglePlayPause
    }, /* @__PURE__ */k(Icon, {
      name: isPlaying ? "pause" : "play",
      size: 16
    }), /* @__PURE__ */k("span", null, isPlaying ? "Pause" : "Play")), /* @__PURE__ */k("button", {
      id: "btn-ff",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: () => onSeekRelative(15e3)
    }, /* @__PURE__ */k(Icon, {
      name: "forward",
      size: 16
    }), /* @__PURE__ */k("span", null, "+15s")), /* @__PURE__ */k("button", {
      id: "btn-audio",
      type: "button",
      class: "focusable hud-btn btn-with-icon" + (activeDrawer === "audio" ? " selected" : ""),
      onClick: () => onSetDrawer(activeDrawer === "audio" ? null : "audio")
    }, /* @__PURE__ */k(Icon, {
      name: "audio",
      size: 16
    }), /* @__PURE__ */k("span", null, "Audio: ", activeAudio ? activeAudio.label : "Default")), /* @__PURE__ */k("button", {
      id: "btn-subs",
      type: "button",
      class: "focusable hud-btn btn-with-icon" + (activeDrawer === "subtitles" ? " selected" : ""),
      onClick: () => onSetDrawer(activeDrawer === "subtitles" ? null : "subtitles")
    }, /* @__PURE__ */k(Icon, {
      name: "subtitles",
      size: 16
    }), /* @__PURE__ */k("span", null, "Subs: ", activeSub ? activeSub.label : "Off")), /* @__PURE__ */k("button", {
      id: "btn-sources",
      type: "button",
      class: "focusable hud-btn btn-with-icon" + (activeDrawer === "sources" ? " selected" : ""),
      onClick: () => onSetDrawer(activeDrawer === "sources" ? null : "sources")
    }, /* @__PURE__ */k(Icon, {
      name: "layers",
      size: 16
    }), /* @__PURE__ */k("span", null, "Source (", allSources.length || 1, ")")), onZapChannel ? /* @__PURE__ */k("button", {
      id: "btn-prev-ch",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: () => onZapChannel(-1)
    }, /* @__PURE__ */k(Icon, {
      name: "rewind",
      size: 16
    }), /* @__PURE__ */k("span", null, "Prev CH")) : null, onZapChannel ? /* @__PURE__ */k("button", {
      id: "btn-next-ch",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: () => onZapChannel(1)
    }, /* @__PURE__ */k(Icon, {
      name: "forward",
      size: 16
    }), /* @__PURE__ */k("span", null, "Next CH")) : null, snapshot.nextEpisode ? /* @__PURE__ */k("button", {
      id: "btn-next-ep",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: onPlayNextEpisode
    }, /* @__PURE__ */k(Icon, {
      name: "forward",
      size: 16
    }), /* @__PURE__ */k("span", null, "Next Ep")) : null, /* @__PURE__ */k("button", {
      id: "btn-back-player",
      type: "button",
      class: "focusable hud-btn btn-with-icon",
      onClick: onClose
    }, /* @__PURE__ */k(Icon, {
      name: "back",
      size: 16
    }), /* @__PURE__ */k("span", null, "Back")), /* @__PURE__ */k("span", {
      id: "player-time",
      class: "player-time"
    }, formatMs(snapshot.currentMs), " / ", formatMs(snapshot.durationMs)))))));
  }

  // src/components/SearchView.tsx
  var DISCOVERY_HINTS = [{
    label: "Sci-Fi",
    query: "Sci-Fi",
    type: ""
  }, {
    label: "Blender Open Movies",
    query: "Big Buck Bunny",
    type: "MOVIE"
  }, {
    label: "Anime Series",
    query: "Anime",
    type: "ANIME"
  }, {
    label: "4K & 1080p Classics",
    query: "Sintel",
    type: "MOVIE"
  }];
  function makeInitials(name) {
    const words = (name || "?").trim().split(/\s+/).filter(Boolean);
    if (words.length >= 2) {
      return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
    }
    return (name || "?").trim().slice(0, 2).toUpperCase();
  }
  function PersonAvatar(props) {
    const {
      apiClient,
      name,
      artworkUrl,
      large
    } = props;
    const resolved = artworkUrl ? apiClient.artworkUrl(artworkUrl, null, 180) : "";
    const [imgErr, setImgErr] = d2(false);
    h2(() => {
      setImgErr(false);
    }, [resolved]);
    const cls = large ? "person-avatar person-avatar-lg" : "person-avatar";
    if (resolved && !imgErr) {
      return /* @__PURE__ */k("div", {
        class: cls
      }, /* @__PURE__ */k("img", {
        src: resolved,
        alt: name,
        onError: () => setImgErr(true)
      }));
    }
    return /* @__PURE__ */k("div", {
      class: cls + " person-avatar-fallback"
    }, makeInitials(name));
  }
  function SearchView(props) {
    const {
      apiClient,
      region,
      onSelectTitle
    } = props;
    const [query, setQuery] = d2("");
    const [typeFilter, setTypeFilter] = d2("");
    const [results, setResults] = d2([]);
    const [peopleResults, setPeopleResults] = d2([]);
    const [selectedPerson, setSelectedPerson] = d2(null);
    const [loading, setLoading] = d2(false);
    const [error, setError] = d2(null);
    const [searched, setSearched] = d2(false);
    const [history, setHistory] = d2(() => loadSearchHistory());
    const debounceRef = A2(null);
    const searchSeqRef = A2(0);
    const resetSearchState = q2(clearInput => {
      if (debounceRef.current !== null) {
        clearTimeout(debounceRef.current);
        debounceRef.current = null;
      }
      searchSeqRef.current += 1;
      if (clearInput) {
        setQuery("");
      }
      setResults([]);
      setPeopleResults([]);
      setSelectedPerson(null);
      setSearched(false);
      setError(null);
      setLoading(false);
    }, []);
    const runSearch = q2((overrideQuery, overrideType, recordHistory = true) => {
      if (debounceRef.current !== null) {
        clearTimeout(debounceRef.current);
        debounceRef.current = null;
      }
      const q3 = (overrideQuery !== void 0 ? overrideQuery : query).trim();
      if (!q3) {
        resetSearchState(false);
        return;
      }
      const activeType = overrideType !== void 0 ? overrideType : typeFilter;
      const seq = ++searchSeqRef.current;
      setLoading(true);
      setError(null);
      setSearched(true);
      if (recordHistory) {
        setHistory(pushSearchHistory(q3));
      }
      if (activeType === "PEOPLE") {
        setResults([]);
        setSelectedPerson(null);
        apiClient.searchPeopleV4(q3).then(people => {
          if (seq !== searchSeqRef.current) return;
          setPeopleResults(people || []);
          setLoading(false);
        }).catch(err => {
          if (seq !== searchSeqRef.current) return;
          setError(err instanceof Error ? err.message : String(err));
          setLoading(false);
        });
        return;
      }
      setPeopleResults([]);
      setSelectedPerson(null);
      apiClient.searchV4(q3, activeType, 1, region).then(res => {
        if (seq !== searchSeqRef.current) return;
        setResults(res.items || []);
        setLoading(false);
      }).catch(err => {
        if (seq !== searchSeqRef.current) return;
        setError(err instanceof Error ? err.message : String(err));
        setLoading(false);
      });
    }, [apiClient, query, region, resetSearchState, typeFilter]);
    h2(() => {
      return () => {
        if (debounceRef.current !== null) {
          clearTimeout(debounceRef.current);
        }
      };
    }, []);
    function handleQueryInput(nextVal) {
      setQuery(nextVal);
      if (debounceRef.current !== null) {
        clearTimeout(debounceRef.current);
        debounceRef.current = null;
      }
      const trimmed = nextVal.trim();
      if (!trimmed) {
        resetSearchState(false);
        return;
      }
      debounceRef.current = setTimeout(() => {
        runSearch(trimmed, typeFilter, false);
      }, 350);
    }
    const trimmedQuery = query.trim();
    const showEmptyResults = !loading && !error && searched && results.length === 0 && (typeFilter !== "PEOPLE" || peopleResults.length === 0 && !selectedPerson);
    return /* @__PURE__ */k("section", {
      id: "view-search",
      class: "view active"
    }, /* @__PURE__ */k("header", {
      class: "view-header search-view-header"
    }, /* @__PURE__ */k("div", {
      class: "browse-eyebrow"
    }, "UNIFIED SEARCH"), /* @__PURE__ */k("h1", null, "Search"), /* @__PURE__ */k("p", {
      class: "muted view-subtitle"
    }, "Search across connected providers, personal libraries, and cast & crew."), /* @__PURE__ */k("div", {
      class: "search-hero-panel"
    }, /* @__PURE__ */k("div", {
      class: "search-bar search-bar-elevated"
    }, /* @__PURE__ */k("span", {
      class: "search-input-icon",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "search",
      size: 20
    })), /* @__PURE__ */k("input", {
      id: "search-input",
      class: "focusable tv-input search-hero-input",
      type: "text",
      placeholder: "Search movies, series, anime, or people...",
      value: query,
      onInput: e3 => handleQueryInput(e3.target.value),
      onKeyDown: e3 => {
        if (e3.key === "Enter") {
          e3.preventDefault();
          if (debounceRef.current !== null) {
            clearTimeout(debounceRef.current);
            debounceRef.current = null;
          }
          runSearch(query, typeFilter, true);
        }
      }
    }), trimmedQuery.length > 0 ? /* @__PURE__ */k("button", {
      id: "search-clear",
      type: "button",
      class: "focusable secondary-btn search-clear-btn btn-with-icon",
      "aria-label": "Clear search",
      onClick: () => resetSearchState(true)
    }, /* @__PURE__ */k(Icon, {
      name: "close",
      size: 16
    }), /* @__PURE__ */k("span", null, "Clear")) : null, /* @__PURE__ */k("button", {
      id: "search-submit",
      type: "button",
      class: "focusable primary-btn btn-with-icon",
      onClick: () => {
        if (debounceRef.current !== null) {
          clearTimeout(debounceRef.current);
          debounceRef.current = null;
        }
        runSearch(query, typeFilter, true);
      }
    }, /* @__PURE__ */k(Icon, {
      name: "search",
      size: 18
    }), /* @__PURE__ */k("span", null, "Search"))), /* @__PURE__ */k("div", {
      class: "chip-row search-filter-chips",
      "aria-label": "Search type filter"
    }, [{
      label: "All",
      value: ""
    }, {
      label: "Movies",
      value: "MOVIE"
    }, {
      label: "Series",
      value: "SERIES"
    }, {
      label: "Anime",
      value: "ANIME"
    }, {
      label: "People",
      value: "PEOPLE"
    }].map(f3 => /* @__PURE__ */k("button", {
      key: f3.label,
      type: "button",
      class: "focusable chip-btn" + (typeFilter === f3.value ? " selected" : ""),
      onClick: () => {
        if (debounceRef.current !== null) {
          clearTimeout(debounceRef.current);
          debounceRef.current = null;
        }
        setTypeFilter(f3.value);
        if (query.trim()) {
          runSearch(query, f3.value, false);
        }
      }
    }, f3.label))), history.length > 0 ? /* @__PURE__ */k("div", {
      class: "history-chip-row"
    }, /* @__PURE__ */k("span", {
      class: "history-label"
    }, "Recent:"), history.map(hItem => /* @__PURE__ */k("button", {
      key: hItem,
      type: "button",
      class: "focusable chip-btn chip-sm",
      onClick: () => {
        if (debounceRef.current !== null) {
          clearTimeout(debounceRef.current);
          debounceRef.current = null;
        }
        setQuery(hItem);
        runSearch(hItem, typeFilter, true);
      }
    }, hItem)), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn chip-sm",
      onClick: () => {
        clearSearchHistory();
        setHistory([]);
      }
    }, "Clear History")) : null)), /* @__PURE__ */k("div", {
      id: "search-results",
      class: "scroll-area"
    }, loading ? /* @__PURE__ */k("div", {
      class: "grid-area"
    }, [1, 2, 3, 4, 5, 6].map(n2 => /* @__PURE__ */k("div", {
      key: n2,
      class: "skeleton-card"
    }, /* @__PURE__ */k("div", {
      class: "skeleton-poster skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line short skeleton-shimmer"
    })))) : null, error ? /* @__PURE__ */k("div", {
      class: "status-banner error-banner",
      role: "alert"
    }, /* @__PURE__ */k("div", {
      class: "status-banner-body"
    }, /* @__PURE__ */k("strong", null, "Search failed"), /* @__PURE__ */k("p", {
      class: "muted"
    }, error)), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: () => runSearch(query, typeFilter, false)
    }, "Retry"))) : null, !loading && !error && !searched ? /* @__PURE__ */k("div", {
      class: "empty-state-card empty-state-rich"
    }, /* @__PURE__ */k("div", {
      class: "empty-icon-circle",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "compass",
      size: 38
    })), /* @__PURE__ */k("h3", null, "Stream-First Unified Search"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Type a title, genre, or actor above to query all enabled streaming providers and personal media libraries at once."), /* @__PURE__ */k("div", {
      class: "chip-row search-hint-chips",
      "aria-label": "Quick search suggestions"
    }, DISCOVERY_HINTS.map(hint => /* @__PURE__ */k("button", {
      key: hint.label,
      type: "button",
      class: "focusable chip-btn chip-sm",
      onClick: () => {
        if (debounceRef.current !== null) {
          clearTimeout(debounceRef.current);
          debounceRef.current = null;
        }
        setQuery(hint.query);
        setTypeFilter(hint.type);
        runSearch(hint.query, hint.type, true);
      }
    }, hint.label)))) : null, !loading && !error && searched && typeFilter === "PEOPLE" && selectedPerson ? /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "person-detail-card"
    }, /* @__PURE__ */k(PersonAvatar, {
      apiClient,
      name: selectedPerson.name,
      artworkUrl: selectedPerson.profileArtworkUrl,
      large: true
    }), /* @__PURE__ */k("div", {
      class: "person-detail-body"
    }, /* @__PURE__ */k("div", {
      class: "person-detail-top"
    }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "browse-eyebrow"
    }, "PERSON FILMOGRAPHY"), /* @__PURE__ */k("h2", null, selectedPerson.name), selectedPerson.knownForDepartment ? /* @__PURE__ */k("div", {
      class: "person-dept"
    }, selectedPerson.knownForDepartment) : null), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: () => setSelectedPerson(null)
    }, /* @__PURE__ */k(Icon, {
      name: "back",
      size: 16
    }), /* @__PURE__ */k("span", null, "Back to People Results"))), selectedPerson.biography ? /* @__PURE__ */k("p", {
      class: "muted person-bio"
    }, selectedPerson.biography.slice(0, 320)) : null)), /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Credits"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, selectedPerson.credits.length, " titles")), /* @__PURE__ */k("div", {
      class: "grid-area"
    }, selectedPerson.credits.map(item => /* @__PURE__ */k(MediaCard, {
      key: "person-credit:" + item.canonicalId,
      item,
      apiClient,
      onSelect: onSelectTitle
    })))) : null, !loading && !error && searched && typeFilter === "PEOPLE" && !selectedPerson && peopleResults.length > 0 ? /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "People Matching \u201C", trimmedQuery, "\u201D"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, peopleResults.length, " found")), /* @__PURE__ */k("div", {
      class: "grid-area"
    }, peopleResults.map(person => /* @__PURE__ */k("button", {
      key: person.personId,
      type: "button",
      class: "focusable person-card",
      onClick: () => {
        const seq = searchSeqRef.current;
        setLoading(true);
        apiClient.getPersonDetailsV4(person.personId).then(details => {
          if (seq !== searchSeqRef.current) return;
          setSelectedPerson(details);
          setLoading(false);
        }).catch(err => {
          if (seq !== searchSeqRef.current) return;
          setError(err instanceof Error ? err.message : String(err));
          setLoading(false);
        });
      }
    }, /* @__PURE__ */k(PersonAvatar, {
      apiClient,
      name: person.name,
      artworkUrl: person.profileArtworkUrl
    }), /* @__PURE__ */k("div", {
      class: "person-card-name"
    }, person.name), /* @__PURE__ */k("div", {
      class: "person-card-dept"
    }, person.knownForDepartment || "Cast & Crew"), person.knownForTitles && person.knownForTitles.length > 0 ? /* @__PURE__ */k("div", {
      class: "person-card-known muted"
    }, person.knownForTitles.slice(0, 2).join(" \u2022 ")) : null)))) : null, showEmptyResults ? /* @__PURE__ */k("div", {
      class: "empty-state-card empty-state-rich"
    }, /* @__PURE__ */k("div", {
      class: "empty-icon-circle",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "search",
      size: 38
    })), /* @__PURE__ */k("h3", null, "No matching titles found"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Nothing relevant matched \u201C", trimmedQuery, "\u201D", typeFilter ? " in this category" : "", ". Try another spelling, clear the search, or expand to all types."), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: () => resetSearchState(true)
    }, "Clear Search"), typeFilter !== "" ? /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: () => {
        if (debounceRef.current !== null) {
          clearTimeout(debounceRef.current);
          debounceRef.current = null;
        }
        setTypeFilter("");
        runSearch(query, "", false);
      }
    }, "Show All Types") : null)) : null, !loading && !error && results.length > 0 ? /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "section-header-row"
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Results for \u201C", trimmedQuery, "\u201D"), /* @__PURE__ */k("div", {
      class: "section-count muted"
    }, results.length, " titles")), /* @__PURE__ */k("div", {
      class: "grid-area"
    }, results.map(item => /* @__PURE__ */k(MediaCard, {
      key: item.canonicalId + ":" + item.id,
      item,
      apiClient,
      onSelect: onSelectTitle
    })))) : null));
  }

  // src/components/SettingsView.tsx
  var REGION_OPTIONS = ["IN", "US", "GB", "CA", "AU", "DE", "JP"];
  var AUDIO_LANG_OPTIONS = [{
    label: "English (en)",
    value: "en"
  }, {
    label: "Hindi (hi)",
    value: "hi"
  }, {
    label: "Japanese (ja)",
    value: "ja"
  }, {
    label: "Spanish (es)",
    value: "es"
  }, {
    label: "French (fr)",
    value: "fr"
  }, {
    label: "Korean (ko)",
    value: "ko"
  }];
  var SUB_LANG_OPTIONS = [{
    label: "English (en)",
    value: "en"
  }, {
    label: "Off",
    value: "off"
  }, {
    label: "Hindi (hi)",
    value: "hi"
  }, {
    label: "Spanish (es)",
    value: "es"
  }, {
    label: "French (fr)",
    value: "fr"
  }, {
    label: "Japanese (ja)",
    value: "ja"
  }];
  var FONT_SIZE_OPTIONS = [{
    label: "Small",
    value: "small"
  }, {
    label: "Medium",
    value: "medium"
  }, {
    label: "Large",
    value: "large"
  }];
  var SUB_COLOR_OPTIONS = [{
    label: "White",
    value: "#FFFFFF"
  }, {
    label: "Yellow",
    value: "#FDE047"
  }, {
    label: "Ice Blue",
    value: "#93C5FD"
  }];
  var SUB_BG_OPTIONS = [{
    label: "None",
    value: "none"
  }, {
    label: "Translucent",
    value: "translucent"
  }, {
    label: "Solid",
    value: "solid"
  }];
  function SettingsView(props) {
    const {
      serverUrl,
      health,
      activeProfile,
      profiles,
      preferences,
      testMessage,
      onSaveServerUrl,
      onSavePreferences,
      onSwitchProfile
    } = props;
    const hasProfiles = Boolean(profiles && profiles.length > 0 && onSwitchProfile);
    const [activeTab, setActiveTab] = d2("server");
    const [inputUrl, setInputUrl] = d2(serverUrl);
    const [draftPrefs, setDraftPrefs] = d2(preferences);
    h2(() => {
      setInputUrl(serverUrl);
    }, [serverUrl]);
    h2(() => {
      setDraftPrefs(preferences);
    }, [preferences]);
    h2(() => {
      if (activeTab === "profiles" && !hasProfiles) {
        setActiveTab("server");
      }
    }, [activeTab, hasProfiles]);
    function updateSub(patch) {
      setDraftPrefs(prev => ({
        ...prev,
        subtitle: {
          ...prev.subtitle,
          ...patch
        }
      }));
    }
    const navTabs = [{
      id: "server",
      label: "Connection",
      icon: "server"
    }, {
      id: "playback",
      label: "Playback & Subtitles",
      icon: "sliders"
    }];
    if (hasProfiles) {
      navTabs.push({
        id: "profiles",
        label: "Profiles",
        icon: "user"
      });
    }
    navTabs.push({
      id: "providers",
      label: "Providers & Health",
      icon: "shield"
    });
    navTabs.push({
      id: "about",
      label: "About & Attribution",
      icon: "info"
    });
    const resolvedTab = activeTab === "profiles" && !hasProfiles ? "server" : activeTab;
    return /* @__PURE__ */k("section", {
      id: "view-settings",
      class: "view active"
    }, /* @__PURE__ */k("header", {
      class: "view-header"
    }, /* @__PURE__ */k("div", {
      class: "browse-eyebrow"
    }, "SYSTEM PREFERENCES"), /* @__PURE__ */k("h1", null, "Settings & Companion Server"), /* @__PURE__ */k("p", {
      class: "muted view-subtitle"
    }, "Manage your Companion Server connection, playback defaults, provider health, and TV profile.")), /* @__PURE__ */k("div", {
      class: "settings-shell"
    }, /* @__PURE__ */k("nav", {
      class: "settings-subnav",
      "aria-label": "Settings sections"
    }, navTabs.map(tab => {
      const isSelected = resolvedTab === tab.id;
      return /* @__PURE__ */k("button", {
        key: tab.id,
        type: "button",
        "data-settings-tab": tab.id,
        class: "focusable settings-nav-btn" + (isSelected ? " selected" : ""),
        "aria-selected": isSelected ? "true" : "false",
        onClick: () => setActiveTab(tab.id)
      }, /* @__PURE__ */k("span", {
        class: "settings-nav-icon",
        "aria-hidden": "true"
      }, /* @__PURE__ */k(Icon, {
        name: tab.icon,
        size: 18
      })), /* @__PURE__ */k("span", null, tab.label));
    })), /* @__PURE__ */k("div", {
      class: "settings-content scroll-area"
    }, /* @__PURE__ */k("div", {
      id: "settings-panel-server",
      "data-settings-panel": "server",
      class: "settings-panel settings-card" + (resolvedTab === "server" ? "" : " hidden")
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Companion Server Connection"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Enter the LAN URL of your CloudStream Companion Server (e.g.", " ", /* @__PURE__ */k("code", null, "http://192.168.1.50:8095"), ")."), /* @__PURE__ */k("div", {
      class: "search-bar"
    }, /* @__PURE__ */k("input", {
      id: "server-url-input",
      class: "focusable tv-input",
      type: "text",
      placeholder: "http://192.168.1.x:8095",
      value: inputUrl,
      onInput: e3 => setInputUrl(e3.target.value)
    }), /* @__PURE__ */k("button", {
      id: "server-save-btn",
      type: "button",
      class: "focusable primary-btn",
      onClick: () => onSaveServerUrl(inputUrl)
    }, "Save & Test")), testMessage ? /* @__PURE__ */k("div", {
      id: "server-test-result",
      class: "muted settings-status-msg"
    }, testMessage) : null), /* @__PURE__ */k("div", {
      id: "settings-panel-playback",
      "data-settings-panel": "playback",
      class: "settings-panel settings-card" + (resolvedTab === "playback" ? "" : " hidden")
    }, /* @__PURE__ */k("div", {
      class: "header-row settings-panel-header"
    }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Playback & Subtitle Preferences"), /* @__PURE__ */k("p", {
      class: "muted settings-panel-sub"
    }, "Profile:", " ", /* @__PURE__ */k("strong", null, activeProfile ? activeProfile.name + " (" + activeProfile.id + ")" : "default"), " ", "\u2022 Device Target: ", /* @__PURE__ */k("strong", null, "20TV_BASIC2 (1080p @ 60fps, 20 Mbps max)"))), /* @__PURE__ */k("button", {
      id: "btn-save-preferences",
      type: "button",
      class: "focusable primary-btn btn-with-icon",
      onClick: () => onSavePreferences(draftPrefs)
    }, /* @__PURE__ */k(Icon, {
      name: "check",
      size: 18
    }), /* @__PURE__ */k("span", null, "Save Preferences"))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Region"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, REGION_OPTIONS.map(reg => /* @__PURE__ */k("button", {
      key: reg,
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.region === reg ? " selected" : ""),
      onClick: () => setDraftPrefs(prev => ({
        ...prev,
        region: reg
      }))
    }, reg)))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Preferred Audio Language"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, AUDIO_LANG_OPTIONS.map(opt => /* @__PURE__ */k("button", {
      key: opt.value,
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.preferredLang === opt.value ? " selected" : ""),
      onClick: () => setDraftPrefs(prev => ({
        ...prev,
        preferredLang: opt.value
      }))
    }, opt.label)))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Preferred Subtitle Language"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, SUB_LANG_OPTIONS.map(opt => /* @__PURE__ */k("button", {
      key: opt.value,
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.subtitleLang === opt.value ? " selected" : ""),
      onClick: () => setDraftPrefs(prev => ({
        ...prev,
        subtitleLang: opt.value
      }))
    }, opt.label)))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Subtitle Font Size"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, FONT_SIZE_OPTIONS.map(opt => /* @__PURE__ */k("button", {
      key: opt.value,
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.subtitle.fontSize === opt.value ? " selected" : ""),
      onClick: () => updateSub({
        fontSize: opt.value
      })
    }, opt.label)))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Subtitle Color"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, SUB_COLOR_OPTIONS.map(opt => /* @__PURE__ */k("button", {
      key: opt.value,
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.subtitle.color === opt.value ? " selected" : ""),
      onClick: () => updateSub({
        color: opt.value
      })
    }, opt.label)))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Subtitle Background"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, SUB_BG_OPTIONS.map(opt => /* @__PURE__ */k("button", {
      key: opt.value,
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.subtitle.background === opt.value ? " selected" : ""),
      onClick: () => updateSub({
        background: opt.value
      })
    }, opt.label)))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Default Subtitle Delay:", " ", /* @__PURE__ */k("strong", null, draftPrefs.subtitle.defaultDelayMs >= 0 ? "+" : "", draftPrefs.subtitle.defaultDelayMs, "ms")), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn",
      onClick: () => updateSub({
        defaultDelayMs: Math.max(-5e3, draftPrefs.subtitle.defaultDelayMs - 250)
      })
    }, "-250ms"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn",
      onClick: () => updateSub({
        defaultDelayMs: 0
      })
    }, "Reset (0ms)"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn",
      onClick: () => updateSub({
        defaultDelayMs: Math.min(5e3, draftPrefs.subtitle.defaultDelayMs + 250)
      })
    }, "+250ms"))), /* @__PURE__ */k("div", {
      class: "settings-group"
    }, /* @__PURE__ */k("div", {
      class: "settings-label"
    }, "Autoplay Next Episode"), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn" + (draftPrefs.autoplayNext ? " selected" : ""),
      onClick: () => setDraftPrefs(prev => ({
        ...prev,
        autoplayNext: true
      }))
    }, "On"), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable chip-btn" + (!draftPrefs.autoplayNext ? " selected" : ""),
      onClick: () => setDraftPrefs(prev => ({
        ...prev,
        autoplayNext: false
      }))
    }, "Off")))), hasProfiles ? /* @__PURE__ */k("div", {
      id: "settings-panel-profiles",
      "data-settings-panel": "profiles",
      class: "settings-panel settings-card" + (resolvedTab === "profiles" ? "" : " hidden")
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "User Profiles"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Switch between household profiles for isolated Continue Watching, Watchlist, and Kids rating filters."), /* @__PURE__ */k("div", {
      class: "chip-row"
    }, profiles.map(prof => /* @__PURE__ */k("button", {
      key: prof.id,
      type: "button",
      class: "focusable chip-btn" + (activeProfile && activeProfile.id === prof.id ? " selected" : ""),
      onClick: () => onSwitchProfile(prof)
    }, prof.name, prof.isKids ? " (Kids)" : "")))) : null, /* @__PURE__ */k("div", {
      id: "settings-panel-providers",
      "data-settings-panel": "providers",
      class: "settings-panel settings-card" + (resolvedTab === "providers" ? "" : " hidden")
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Connected Providers & Health"), health ? /* @__PURE__ */k("div", {
      class: "provider-health-list"
    }, /* @__PURE__ */k("div", {
      class: "muted"
    }, "Server v", health.version, " \u2022 DB Schema v", health.dbMigrationVersion, " \u2022 Providers:", " ", health.providers.length), health.providers.map(p3 => {
      const statusLabel = p3.enabled ? p3.healthStatus : "DISABLED";
      const isHealthy = p3.enabled && p3.healthStatus === "HEALTHY";
      const isDanger = p3.enabled && (p3.healthStatus === "CIRCUIT_OPEN" || p3.healthStatus === "CONFIG_ERROR" || p3.healthStatus === "NEEDS_AUTH");
      const badgeClass = isHealthy ? "badge-ok" : isDanger ? "badge-danger" : "badge-warn";
      return /* @__PURE__ */k("div", {
        key: p3.id,
        class: "provider-health-row"
      }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("strong", null, p3.name), " ", /* @__PURE__ */k("span", {
        class: "muted"
      }, "(", p3.kind, p3.capabilities && p3.capabilities.length > 0 ? " \u2022 " + p3.capabilities.join(", ") : "", ")"), p3.lastError ? /* @__PURE__ */k("div", {
        class: "provider-last-error"
      }, p3.lastError) : null), /* @__PURE__ */k("div", {
        class: "provider-health-right"
      }, p3.failureCount > 0 ? /* @__PURE__ */k("span", {
        class: "muted provider-failure-count"
      }, "Failures: ", p3.failureCount) : null, /* @__PURE__ */k("span", {
        class: badgeClass
      }, statusLabel)));
    })) : /* @__PURE__ */k("p", {
      class: "muted"
    }, "Server disconnected. Save & Test a Companion Server URL in Connection.")), /* @__PURE__ */k("div", {
      id: "settings-panel-about",
      "data-settings-panel": "about",
      class: "settings-panel settings-card" + (resolvedTab === "about" ? "" : " hidden")
    }, /* @__PURE__ */k("div", {
      class: "section-title"
    }, "Device Profile & Attribution"), /* @__PURE__ */k("div", {
      class: "about-spec-grid"
    }, /* @__PURE__ */k("div", {
      class: "about-spec-row"
    }, /* @__PURE__ */k("span", {
      class: "muted"
    }, "TV Model Profile"), /* @__PURE__ */k("strong", null, "Samsung 2020 4-Series (20TV_BASIC2)")), /* @__PURE__ */k("div", {
      class: "about-spec-row"
    }, /* @__PURE__ */k("span", {
      class: "muted"
    }, "Runtime Platform"), /* @__PURE__ */k("strong", null, "Tizen 5.5 \u2022 Chromium M69")), /* @__PURE__ */k("div", {
      class: "about-spec-row"
    }, /* @__PURE__ */k("span", {
      class: "muted"
    }, "Playback Envelope"), /* @__PURE__ */k("strong", null, "1920\xD71080 @ 60fps \u2022 \u2264 20 Mbps \u2022 H.264 / HEVC L4.1")), /* @__PURE__ */k("div", {
      class: "about-spec-row"
    }, /* @__PURE__ */k("span", {
      class: "muted"
    }, "Audio Support"), /* @__PURE__ */k("strong", null, "AAC \u2022 AC3 \u2022 EAC3 (DTS / TrueHD / AV1 filtered)"))), /* @__PURE__ */k("div", {
      class: "section-title about-attribution-title"
    }, "Attribution"), /* @__PURE__ */k("p", {
      class: "muted about-attribution-copy"
    }, "Metadata enrichment, synopsis, cast, and artwork provided by TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB.")))));
  }

  // src/components/Sidebar.tsx
  function hasEnabledLiveProvider(health) {
    if (!health || !health.providers) return false;
    return health.providers.some(p3 => p3.enabled && (String(p3.kind || "").toUpperCase() === "LIVE" || Array.isArray(p3.capabilities) && p3.capabilities.indexOf("LIVE") !== -1));
  }
  function Sidebar(props) {
    const {
      activeView,
      prevView,
      statusText,
      statusOk,
      activeProfile,
      health,
      onNavigate
    } = props;
    const [expanded, setExpanded] = d2(false);
    const currentHighlight = activeView === "details" ? prevView : activeView;
    const pillClass = statusOk === true ? "status-pill ok" : statusOk === false ? "status-pill err" : "status-pill";
    const showLive = hasEnabledLiveProvider(health);
    const navItems = [{
      id: "home",
      icon: "home",
      label: "Home"
    }, {
      id: "movies",
      icon: "movies",
      label: "Movies"
    }, {
      id: "series",
      icon: "series",
      label: "Series"
    }, {
      id: "anime",
      icon: "anime",
      label: "Anime"
    }, {
      id: "library",
      icon: "library",
      label: "Library"
    }, {
      id: "watchlist",
      icon: "watchlist",
      label: "My List"
    }, {
      id: "search",
      icon: "search",
      label: "Search"
    }];
    if (showLive) {
      navItems.push({
        id: "live",
        icon: "live",
        label: "Live"
      });
    }
    navItems.push({
      id: "settings",
      icon: "settings",
      label: "Settings"
    });
    return /* @__PURE__ */k("aside", {
      id: "sidebar",
      class: expanded ? "sidebar-expanded" : "sidebar-compact",
      onFocusIn: () => setExpanded(true),
      onFocusOut: e3 => {
        const nextTarget = e3.relatedTarget;
        if (!nextTarget || !e3.currentTarget.contains(nextTarget)) {
          setExpanded(false);
        }
      },
      onMouseEnter: () => setExpanded(true),
      onMouseLeave: () => setExpanded(false)
    }, /* @__PURE__ */k("div", {
      class: "brand"
    }, /* @__PURE__ */k("span", {
      class: "brand-dot"
    }), /* @__PURE__ */k("span", {
      class: "brand-label"
    }, "CloudStream")), activeProfile ? /* @__PURE__ */k("div", {
      class: "profile-badge",
      title: activeProfile.name
    }, /* @__PURE__ */k("span", {
      class: "profile-avatar"
    }, activeProfile.name.slice(0, 1).toUpperCase()), /* @__PURE__ */k("span", {
      class: "profile-name"
    }, activeProfile.name)) : null, /* @__PURE__ */k("nav", {
      id: "nav-list",
      "aria-label": "Main navigation"
    }, navItems.map(item => {
      const isSelected = currentHighlight === item.id;
      return /* @__PURE__ */k("button", {
        key: item.id,
        type: "button",
        class: "nav-btn focusable" + (isSelected ? " active-nav selected" : ""),
        "data-nav": item.id,
        "aria-current": isSelected ? "page" : void 0,
        onClick: () => onNavigate(item.id)
      }, /* @__PURE__ */k("span", {
        class: "nav-icon",
        "aria-hidden": "true"
      }, /* @__PURE__ */k(Icon, {
        name: item.icon,
        size: 20
      })), /* @__PURE__ */k("span", {
        class: "nav-label"
      }, item.label));
    })), /* @__PURE__ */k("div", {
      id: "server-status",
      class: pillClass,
      title: statusText
    }, /* @__PURE__ */k("span", {
      class: "status-dot"
    }), /* @__PURE__ */k("span", {
      class: "status-label"
    }, statusText)));
  }

  // src/components/SourcePickerModal.tsx
  function getSourceSpecPills(s3) {
    const pills = [];
    if (s3.qualityLabel) pills.push(s3.qualityLabel);else if (s3.height) pills.push(s3.height + "p");
    if (s3.container) pills.push(s3.container.toUpperCase());
    if (s3.videoCodec) pills.push(s3.videoCodec.toUpperCase());
    if (s3.audioCodec) pills.push(s3.audioCodec.toUpperCase());
    if (s3.bitrateBps && s3.bitrateBps > 0) {
      pills.push((s3.bitrateBps / 1e6).toFixed(1) + " Mbps");
    }
    return pills;
  }
  function formatIncompatibilityReason(s3) {
    if (s3.compatible !== false) return "";
    const hints = [];
    const rawReason = s3.reason ? s3.reason.trim() : "";
    const lowerReason = rawReason.toLowerCase();
    const vCodec = (s3.videoCodec || "").toLowerCase();
    const aCodec = (s3.audioCodec || "").toLowerCase();
    if (s3.height && s3.height > 1080 || lowerReason.indexOf("2160") !== -1 || lowerReason.indexOf("4k") !== -1 || lowerReason.indexOf("1080p") !== -1) {
      hints.push("Exceeds this TV's 1080p Full HD limit");
    }
    if (vCodec === "av01" || vCodec === "av1" || lowerReason.indexOf("av1") !== -1) {
      hints.push("AV1 video cannot be decoded on 2020 Samsung TVs");
    }
    if (aCodec === "dts" || aCodec === "truehd" || lowerReason.indexOf("dts") !== -1 || lowerReason.indexOf("truehd") !== -1) {
      hints.push("DTS/TrueHD audio is unsupported by TV speakers");
    }
    if (s3.bitrateBps && s3.bitrateBps > 2e7) {
      hints.push("Bitrate exceeds the 20 Mbps Wi-Fi/hardware cap");
    }
    if (rawReason) {
      if (hints.length > 0 && rawReason.length < 48) {
        return rawReason + " (" + hints.join("; ") + ")";
      }
      return rawReason;
    }
    if (hints.length > 0) {
      return hints.join(". ") + ".";
    }
    return "This stream format is not supported on Samsung 2020 1080p TVs (requires H.264/HEVC up to 1080p with AAC/AC3/EAC3 audio).";
  }
  function sortSourcesByCompatibility(list) {
    const compatible = [];
    const incompatible = [];
    for (let i3 = 0; i3 < list.length; i3++) {
      if (list[i3].compatible === false) {
        incompatible.push(list[i3]);
      } else {
        compatible.push(list[i3]);
      }
    }
    return compatible.concat(incompatible);
  }
  function SourcePickerModal(props) {
    const {
      apiClient,
      details,
      onSelectSource,
      onClose
    } = props;
    const [sources, setSources] = d2(() => sortSourcesByCompatibility(details.sources || []));
    const [loading, setLoading] = d2(true);
    const [error, setError] = d2(null);
    h2(() => {
      let active = true;
      setLoading(true);
      setError(null);
      apiClient.getTitleSourcesV4(details.canonicalId).then(fetched => {
        if (!active) return;
        const merged = [];
        const seen = {};
        const combined = (fetched || []).concat(details.sources || []);
        for (let i3 = 0; i3 < combined.length; i3++) {
          const s3 = combined[i3];
          const key = s3.providerId + ":" + s3.providerItemId + ":" + s3.label;
          if (!seen[key]) {
            seen[key] = true;
            merged.push(s3);
          }
        }
        setSources(sortSourcesByCompatibility(merged));
        setLoading(false);
      }).catch(err => {
        if (!active) return;
        setSources(sortSourcesByCompatibility(details.sources || []));
        setError(err instanceof Error ? err.message : String(err));
        setLoading(false);
      });
      return () => {
        active = false;
      };
    }, [apiClient, details.canonicalId, details.sources]);
    const compatibleCount = sources.filter(s3 => s3.compatible !== false).length;
    return /* @__PURE__ */k("div", {
      id: "source-picker-modal",
      class: "modal",
      role: "dialog",
      "aria-modal": "true",
      "aria-label": "Choose Source"
    }, /* @__PURE__ */k("div", {
      class: "modal-box source-picker-box"
    }, /* @__PURE__ */k("div", {
      class: "header-row source-picker-header"
    }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("div", {
      class: "browse-eyebrow"
    }, "STREAM SELECTION"), /* @__PURE__ */k("h2", null, "Choose Source \u2014 ", details.title)), /* @__PURE__ */k("button", {
      id: "btn-close-source-picker",
      type: "button",
      class: "focusable secondary-btn btn-with-icon",
      onClick: onClose
    }, /* @__PURE__ */k(Icon, {
      name: "close",
      size: 16
    }), /* @__PURE__ */k("span", null, "Close"))), /* @__PURE__ */k("p", {
      class: "muted source-picker-subtitle"
    }, "Verified for Samsung 20TV_BASIC2 (1080p @ 60fps, H.264/HEVC Level 4.1, AAC/AC3/EAC3).", !loading && sources.length > 0 ? " " + compatibleCount + " of " + sources.length + " compatible." : ""), loading ? /* @__PURE__ */k("p", {
      class: "muted"
    }, "Checking available sources...") : null, error && sources.length === 0 ? /* @__PURE__ */k("p", {
      class: "muted"
    }, "Failed to load sources: ", error) : null, !loading && sources.length === 0 ? /* @__PURE__ */k("p", {
      class: "muted"
    }, "No in-app sources are available for this title.") : null, /* @__PURE__ */k("div", {
      class: "link-list source-card-list"
    }, sources.map(s3 => {
      const incompatible = s3.compatible === false;
      const specPills = getSourceSpecPills(s3);
      const reasonText = incompatible ? formatIncompatibilityReason(s3) : "";
      return /* @__PURE__ */k("button", {
        key: s3.providerId + ":" + s3.providerItemId + ":" + s3.label,
        type: "button",
        class: "focusable source-option-btn source-card" + (incompatible ? " is-unavailable" : ""),
        disabled: incompatible,
        onClick: () => onSelectSource(s3)
      }, /* @__PURE__ */k("div", {
        class: "source-option-main"
      }, /* @__PURE__ */k("div", {
        class: "source-card-top"
      }, /* @__PURE__ */k("span", {
        class: "card-source-badge source-provider-pill"
      }, s3.providerName), /* @__PURE__ */k("span", {
        class: "source-option-label"
      }, s3.label)), specPills.length > 0 ? /* @__PURE__ */k("div", {
        class: "source-spec-row"
      }, specPills.map(pill => /* @__PURE__ */k("span", {
        key: pill,
        class: "source-spec-pill"
      }, pill))) : null, incompatible && reasonText ? /* @__PURE__ */k("div", {
        class: "source-incompat-reason"
      }, /* @__PURE__ */k(Icon, {
        name: "alert",
        size: 15
      }), /* @__PURE__ */k("span", null, reasonText)) : null), /* @__PURE__ */k("span", {
        class: "source-status-pill " + (incompatible ? "badge-warn" : "badge-ok")
      }, incompatible ? "Incompatible" : "Ready to Play"));
    }))));
  }

  // src/components/WatchlistView.tsx
  function WatchlistView(props) {
    const {
      apiClient,
      items,
      loading,
      error,
      onSelectTitle,
      onRemove,
      onRefresh,
      onExplore
    } = props;
    return /* @__PURE__ */k("section", {
      id: "view-watchlist",
      class: "view active"
    }, /* @__PURE__ */k("header", {
      class: "view-header"
    }, /* @__PURE__ */k("div", {
      class: "header-row"
    }, /* @__PURE__ */k("div", null, /* @__PURE__ */k("h1", null, "My List"), /* @__PURE__ */k("p", {
      class: "muted view-subtitle"
    }, "Your saved movies, series, and anime in one personal collection.")), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn",
      onClick: onRefresh
    }, "Refresh"))), /* @__PURE__ */k("div", {
      class: "scroll-area"
    }, error ? /* @__PURE__ */k("div", {
      class: "status-banner error-banner",
      role: "alert"
    }, /* @__PURE__ */k("div", {
      class: "status-banner-body"
    }, /* @__PURE__ */k("strong", null, "Failed to load My List"), /* @__PURE__ */k("p", {
      class: "muted"
    }, error)), /* @__PURE__ */k("div", {
      class: "status-banner-actions"
    }, /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: onRefresh
    }, "Retry"))) : null, loading ? /* @__PURE__ */k("div", {
      class: "grid-area"
    }, [1, 2, 3, 4, 5, 6].map(n2 => /* @__PURE__ */k("div", {
      key: n2,
      class: "skeleton-card"
    }, /* @__PURE__ */k("div", {
      class: "skeleton-poster skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line skeleton-shimmer"
    }), /* @__PURE__ */k("div", {
      class: "skeleton-line short skeleton-shimmer"
    })))) : null, !loading && !error && items.length === 0 ? /* @__PURE__ */k("div", {
      class: "empty-state-card empty-state-rich"
    }, /* @__PURE__ */k("div", {
      class: "empty-icon-circle",
      "aria-hidden": "true"
    }, /* @__PURE__ */k(Icon, {
      name: "bookmark",
      size: 38
    })), /* @__PURE__ */k("h3", null, "Start building your watchlist"), /* @__PURE__ */k("p", {
      class: "muted"
    }, "Save any movie, series, or anime from its details page to keep it ready for your next watch night."), onExplore ? /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: onExplore
    }, "Discover Titles") : null) : null, !loading && !error && items.length > 0 ? /* @__PURE__ */k("div", {
      class: "grid-area"
    }, items.map(item => /* @__PURE__ */k("div", {
      key: item.canonicalId,
      class: "watchlist-card-wrap"
    }, /* @__PURE__ */k(MediaCard, {
      item: {
        id: item.canonicalId,
        canonicalId: item.canonicalId,
        providerId: item.canonicalId.split(":")[0] || "library",
        mediaId: item.canonicalId,
        title: item.title,
        mediaType: item.mediaType,
        posterArtworkToken: item.posterArtworkToken,
        posterArtworkUrl: item.posterArtworkUrl
      },
      apiClient,
      onSelect: onSelectTitle
    }), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable secondary-btn watchlist-remove-btn",
      onClick: () => onRemove(item.canonicalId)
    }, "Remove")))) : null));
  }

  // src/components/App.tsx
  var MAX_HISTORY_DEPTH = 20;
  var INITIAL_SNAPSHOT = {
    open: false,
    state: "NONE",
    usingAvPlay: false,
    title: "",
    sourceLabel: "",
    currentMs: 0,
    durationMs: 0,
    buffering: false,
    audioTracks: [],
    allAudioTracks: [],
    activeAudioIndex: null,
    subtitles: [],
    activeSubtitleId: null,
    subtitleOffsetMs: 0,
    nextEpisode: null,
    errorMessage: null,
    errorDetails: []
  };
  function App() {
    const apiClientRef = A2(new ApiClient(detectInitialServerUrl()));
    const videoElRef = A2(null);
    const playerControllerRef = A2(null);
    const [serverUrl, setServerUrl] = d2(apiClientRef.current.getServerUrl());
    const [statusText, setStatusText] = d2("Connecting...");
    const [statusOk, setStatusOk] = d2(null);
    const [health, setHealth] = d2(null);
    const [activeProfile, setActiveProfile] = d2(null);
    const [profiles, setProfiles] = d2([]);
    const [preferences, setPreferences] = d2(() => loadLocalPreferences());
    const [view, setView] = d2("home");
    const [historyStack, setHistoryStack] = d2([]);
    const [homeData, setHomeData] = d2(null);
    const [homeLoading, setHomeLoading] = d2(false);
    const [homeError, setHomeError] = d2(null);
    const [watchlist, setWatchlist] = d2([]);
    const [watchlistLoading, setWatchlistLoading] = d2(false);
    const [watchlistError, setWatchlistError] = d2(null);
    const [details, setDetails] = d2(null);
    const [detailsLoading, setDetailsLoading] = d2(false);
    const [detailsError, setDetailsError] = d2(null);
    const [liveChannelQueue, setLiveChannelQueue] = d2([]);
    const [activeLiveChannelIndex, setActiveLiveChannelIndex] = d2(-1);
    const [sourcePickerDetails, setSourcePickerDetails] = d2(null);
    const [settingsMsg, setSettingsMsg] = d2("");
    const [externalModal, setExternalModal] = d2(null);
    const [toastMsg, setToastMsg] = d2("");
    const toastTimerRef = A2(null);
    const [playerSnapshot, setPlayerSnapshot] = d2(INITIAL_SNAPSHOT);
    const [hudVisible, setHudVisible] = d2(true);
    const [playerDrawer, setPlayerDrawer] = d2(null);
    const hudTimerRef = A2(null);
    const detailsReqSeqRef = A2(0);
    const enableCommercialOffers = Boolean(health && health.featureFlags && health.featureFlags.enableCommercialOffers === true);
    const enableCommercialOffersRef = A2(enableCommercialOffers);
    enableCommercialOffersRef.current = enableCommercialOffers;
    const detailsRef = A2(details);
    detailsRef.current = details;
    const showToast = q2(msg => {
      setToastMsg(msg);
      if (toastTimerRef.current !== null) {
        clearTimeout(toastTimerRef.current);
      }
      toastTimerRef.current = setTimeout(() => {
        setToastMsg("");
      }, 3200);
    }, []);
    const wakeHud = q2(playingNow => {
      setHudVisible(true);
      if (hudTimerRef.current !== null) {
        clearTimeout(hudTimerRef.current);
      }
      hudTimerRef.current = setTimeout(() => {
        const ctrl = playerControllerRef.current;
        const isPlaying = playingNow !== void 0 ? playingNow : ctrl && ctrl.stateManager.getState() === "PLAYING";
        if (isPlaying) {
          setHudVisible(false);
        }
      }, 5e3);
    }, []);
    if (!playerControllerRef.current) {
      playerControllerRef.current = new PlayerController({
        apiClient: apiClientRef.current,
        getVideoElement: () => {
          if (!videoElRef.current) {
            throw new Error("HTML5 video element not mounted");
          }
          return videoElRef.current;
        },
        callbacks: {
          onSnapshot: snap => {
            setPlayerSnapshot(snap);
          },
          onExternalAction: ext => {
            if (enableCommercialOffersRef.current) {
              setExternalModal(ext);
            } else {
              showToast("No compatible in-app stream found for this source.");
              const activeD = playerControllerRef.current && playerControllerRef.current.getActiveDetails() || detailsRef.current;
              if (activeD) {
                setSourcePickerDetails(activeD);
              }
            }
          },
          onToast: showToast
        }
      });
    }
    const profileId = activeProfile ? activeProfile.id : "default";
    const preferredSubtitleLang = preferences.subtitleLang || "en";
    h2(() => {
      if (playerControllerRef.current) {
        playerControllerRef.current.setSubtitleAppearance(preferences.subtitle);
        playerControllerRef.current.setAutoplayNext(preferences.autoplayNext);
      }
    }, [preferences]);
    const loadHome = q2((profId, regionCode) => {
      setHomeLoading(true);
      setHomeError(null);
      return apiClientRef.current.getHomeV4(profId, regionCode).then(data => {
        setHomeData(data);
        setHomeLoading(false);
      }).catch(err => {
        setHomeError(err instanceof Error ? err.message : String(err));
        setHomeLoading(false);
      });
    }, []);
    const loadWatchlist = q2(profId => {
      setWatchlistLoading(true);
      setWatchlistError(null);
      return apiClientRef.current.getWatchlist(profId).then(items => {
        setWatchlist(items || []);
        setWatchlistLoading(false);
      }).catch(err => {
        setWatchlistError(err instanceof Error ? err.message : String(err));
        setWatchlistLoading(false);
      });
    }, []);
    const fetchTitleDetails = q2((id, profId, regionCode) => {
      const seq = ++detailsReqSeqRef.current;
      setDetailsLoading(true);
      setDetailsError(null);
      apiClientRef.current.getTitleDetailsV4(id, profId, regionCode).then(res => {
        if (seq !== detailsReqSeqRef.current) return;
        setDetails(res);
        setDetailsLoading(false);
      }).catch(err => {
        if (seq !== detailsReqSeqRef.current) return;
        setDetailsError(err instanceof Error ? err.message : String(err));
        setDetailsLoading(false);
      });
    }, []);
    const pushHistoryEntry = q2(entry => {
      setHistoryStack(prev => {
        const last = prev.length > 0 ? prev[prev.length - 1] : null;
        if (last && last.view === entry.view && last.canonicalId === entry.canonicalId) {
          return prev;
        }
        const next = prev.concat([entry]);
        if (next.length > MAX_HISTORY_DEPTH) {
          return next.slice(next.length - MAX_HISTORY_DEPTH);
        }
        return next;
      });
    }, []);
    const connectToServer = q2(targetUrl => {
      if (targetUrl) {
        const clean = saveServerUrl(targetUrl);
        apiClientRef.current.setServerUrl(clean);
        setServerUrl(clean);
      }
      setStatusText("Connecting...");
      setStatusOk(null);
      return apiClientRef.current.getHealth().then(healthRes => {
        setHealth(healthRes);
        setStatusText("Connected (" + healthRes.providers.length + " providers)");
        setStatusOk(true);
        return apiClientRef.current.getProfiles().then(profRes => {
          const selected = profRes.profiles.find(p3 => p3.id === profRes.activeProfileId) || profRes.profiles[0] || {
            id: healthRes.defaultProfileId || "default",
            name: "Family",
            isKids: false,
            preferredLang: "en",
            subtitleLang: "en"
          };
          setProfiles(profRes.profiles || []);
          setActiveProfile(selected);
          const parsedPrefs = parseProfilePreferences(selected);
          setPreferences(parsedPrefs);
          saveLocalPreferences(parsedPrefs);
          return {
            profId: selected.id,
            region: parsedPrefs.region
          };
        });
      }).then(({
        profId,
        region
      }) => {
        setSettingsMsg("Connected to " + apiClientRef.current.getServerUrl());
        return loadHome(profId, region);
      }).catch(err => {
        const msg = err instanceof Error ? err.message : String(err);
        setStatusText("Offline: " + apiClientRef.current.getServerUrl());
        setStatusOk(false);
        setSettingsMsg("Connection failed: " + msg);
        showToast("Cannot reach server at " + apiClientRef.current.getServerUrl());
        throw err;
      });
    }, [loadHome, showToast]);
    const navigateTo = q2(next => {
      setSourcePickerDetails(null);
      if (next === "home") {
        setHistoryStack([]);
      } else if (view !== next) {
        if (view === "details") {
          if (details && details.canonicalId) {
            pushHistoryEntry({
              view: "details",
              canonicalId: details.canonicalId
            });
          }
        } else {
          pushHistoryEntry({
            view
          });
        }
      }
      setView(next);
      if (next === "home") {
        loadHome(profileId, preferences.region);
      } else if (next === "watchlist") {
        loadWatchlist(profileId);
      }
    }, [details, loadHome, loadWatchlist, preferences.region, profileId, pushHistoryEntry, view]);
    const openTitleDetails = q2(id => {
      setSourcePickerDetails(null);
      if (view === "details") {
        if (details && details.canonicalId && details.canonicalId !== id) {
          pushHistoryEntry({
            view: "details",
            canonicalId: details.canonicalId
          });
        }
      } else {
        pushHistoryEntry({
          view
        });
      }
      setView("details");
      fetchTitleDetails(id, profileId, preferences.region);
    }, [details, fetchTitleDetails, preferences.region, profileId, pushHistoryEntry, view]);
    const popNavigationHistory = q2(() => {
      if (historyStack.length === 0) {
        if (view !== "home") {
          setView("home");
          loadHome(profileId, preferences.region);
          return true;
        }
        return false;
      }
      const prev = historyStack[historyStack.length - 1];
      setHistoryStack(stack => stack.slice(0, stack.length - 1));
      if (prev.view === "details" && prev.canonicalId) {
        setView("details");
        fetchTitleDetails(prev.canonicalId, profileId, preferences.region);
      } else {
        setView(prev.view);
        if (prev.view === "home") {
          loadHome(profileId, preferences.region);
        } else if (prev.view === "watchlist") {
          loadWatchlist(profileId);
        }
      }
      return true;
    }, [fetchTitleDetails, historyStack, loadHome, loadWatchlist, preferences.region, profileId, view]);
    const handleSavePreferences = q2((nextPrefs, silent = false) => {
      saveLocalPreferences(nextPrefs);
      setPreferences(nextPrefs);
      if (playerControllerRef.current) {
        playerControllerRef.current.setSubtitleAppearance(nextPrefs.subtitle);
        playerControllerRef.current.setAutoplayNext(nextPrefs.autoplayNext);
      }
      const styleJson = JSON.stringify({
        region: nextPrefs.region,
        autoplayNext: nextPrefs.autoplayNext,
        fontSize: nextPrefs.subtitle.fontSize,
        color: nextPrefs.subtitle.color,
        background: nextPrefs.subtitle.background,
        defaultDelayMs: nextPrefs.subtitle.defaultDelayMs,
        subtitle: nextPrefs.subtitle
      });
      apiClientRef.current.updateProfilePreferencesV4(profileId, {
        preferredLang: nextPrefs.preferredLang,
        subtitleLang: nextPrefs.subtitleLang,
        region: nextPrefs.region,
        autoplayNext: nextPrefs.autoplayNext,
        subtitleStyle: styleJson
      }).then(updatedProfile => {
        setActiveProfile(updatedProfile);
        if (!silent) {
          showToast("Preferences saved");
        }
      }).catch(() => {
        if (!silent) {
          showToast("Saved locally (server offline)");
        }
      });
    }, [profileId, showToast]);
    const handlePlayHero = q2(id => {
      apiClientRef.current.getTitleDetailsV4(id, profileId, preferences.region).then(res => {
        setDetails(res);
        setPlayerDrawer(null);
        wakeHud(true);
        return playerControllerRef.current.playTitle(res, profileId, preferredSubtitleLang);
      }).catch(err => {
        showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [preferences.region, preferredSubtitleLang, profileId, showToast, wakeHud]);
    const handlePlayTitle = q2(d3 => {
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current.playTitle(d3, profileId, preferredSubtitleLang).catch(err => {
        showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [preferredSubtitleLang, profileId, showToast, wakeHud]);
    const handlePlayEpisode = q2((d3, ep) => {
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current.playEpisode(d3, ep, profileId, preferredSubtitleLang).catch(err => {
        showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [preferredSubtitleLang, profileId, showToast, wakeHud]);
    const handleSelectSourceFromPicker = q2(src => {
      const targetDetails = sourcePickerDetails;
      setSourcePickerDetails(null);
      if (!targetDetails) return;
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current.playTitle(targetDetails, profileId, preferredSubtitleLang, {
        providerId: src.providerId,
        mediaId: src.providerItemId
      }).catch(err => {
        showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [preferredSubtitleLang, profileId, showToast, sourcePickerDetails, wakeHud]);
    const handleClosePlayer = q2(() => {
      setPlayerDrawer(null);
      const ctrl = playerControllerRef.current;
      ctrl.stopAndClose(false).then(() => {
        loadHome(profileId, preferences.region);
        if (view === "details" && details) {
          fetchTitleDetails(details.canonicalId || details.id, profileId, preferences.region);
        }
      });
    }, [details, fetchTitleDetails, loadHome, preferences.region, profileId, view]);
    const handleChooseSourceFromError = q2(() => {
      const ctrl = playerControllerRef.current;
      const activeD = ctrl.getActiveDetails() || details;
      setPlayerDrawer(null);
      ctrl.stopAndClose(false, true).then(() => {
        if (activeD) {
          setSourcePickerDetails(activeD);
        } else {
          showToast("No title details available for source selection.");
        }
      });
    }, [details, showToast]);
    const handleToggleWatchlist = q2(d3 => {
      const nextState = !d3.inWatchlist;
      const op = nextState ? apiClientRef.current.addToWatchlist({
        profileId,
        canonicalId: d3.canonicalId,
        title: d3.title,
        mediaType: d3.mediaType,
        posterArtworkToken: d3.posterArtworkToken || null
      }) : apiClientRef.current.removeFromWatchlist(d3.canonicalId, profileId);
      op.then(() => {
        setDetails({
          ...d3,
          inWatchlist: nextState
        });
        showToast(nextState ? "Added to My List" : "Removed from My List");
      }).catch(err => {
        showToast("Watchlist error: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [profileId, showToast]);
    const handleToggleWatched = q2((d3, completed) => {
      apiClientRef.current.markWatchedV4({
        profileId,
        canonicalId: d3.canonicalId,
        completed
      }).then(() => {
        const nextPos = completed ? d3.durationMs || 1 : 0;
        setDetails(prev => prev && prev.canonicalId === d3.canonicalId ? {
          ...prev,
          resumePositionMs: nextPos
        } : prev);
        showToast(completed ? "Marked as watched" : "Marked as unwatched");
      }).catch(err => {
        showToast("Update failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [profileId, showToast]);
    const handleRemoveWatchlist = q2(canonicalId => {
      apiClientRef.current.removeFromWatchlist(canonicalId, profileId).then(() => {
        setWatchlist(prev => prev.filter(item => item.canonicalId !== canonicalId));
        showToast("Removed from My List");
      }).catch(err => {
        showToast("Remove failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [profileId, showToast]);
    const handleSelectAudioTrack = q2(trackIndex => {
      playerControllerRef.current.selectAudioTrack(trackIndex).then(ok => {
        if (ok) {
          const track = playerSnapshot.audioTracks.find(t3 => t3.index === trackIndex);
          showToast("Audio: " + (track ? track.label : "Updated"));
        } else {
          showToast("Audio track switch unavailable mid-stream; active track unchanged.");
        }
      }).catch(() => {
        showToast("Failed to switch audio track");
      });
    }, [playerSnapshot.audioTracks, showToast]);
    const handleCycleAudio = q2(() => {
      const tracks = playerSnapshot.audioTracks;
      if (tracks.length === 0) return;
      const currIdx = tracks.findIndex(t3 => t3.index === playerSnapshot.activeAudioIndex);
      const next = tracks[(currIdx + 1) % tracks.length];
      playerControllerRef.current.selectAudioTrack(next.index).then(ok => {
        if (ok) {
          showToast("Audio: " + next.label);
        } else {
          showToast("Audio track switch unavailable mid-stream; active track unchanged.");
        }
      }).catch(() => {
        showToast("Failed to switch audio track");
      });
    }, [playerSnapshot.activeAudioIndex, playerSnapshot.audioTracks, showToast]);
    const handleSelectSubtitleTrack = q2(trackId => {
      playerControllerRef.current.selectSubtitleTrack(trackId).then(() => {
        if (!trackId) {
          showToast("Subtitles: Off");
        } else {
          const sub = playerSnapshot.subtitles.find(s3 => s3.trackId === trackId);
          showToast("Subtitles: " + (sub ? sub.label : "Updated"));
        }
      }).catch(() => {
        showToast("Failed to load subtitle track");
      });
    }, [playerSnapshot.subtitles, showToast]);
    const handleCycleSubtitle = q2(() => {
      const subs = playerSnapshot.subtitles;
      if (subs.length === 0) return;
      if (!playerSnapshot.activeSubtitleId) {
        handleSelectSubtitleTrack(subs[0].trackId);
        return;
      }
      const idx = subs.findIndex(s3 => s3.trackId === playerSnapshot.activeSubtitleId);
      if (idx === -1 || idx === subs.length - 1) {
        handleSelectSubtitleTrack(null);
      } else {
        handleSelectSubtitleTrack(subs[idx + 1].trackId);
      }
    }, [handleSelectSubtitleTrack, playerSnapshot.activeSubtitleId, playerSnapshot.subtitles]);
    const handleAdjustSubOffset = q2(deltaMs => {
      let nextOffset = playerSnapshot.subtitleOffsetMs + deltaMs;
      if (nextOffset > 5e3) nextOffset = -5e3;
      if (nextOffset < -5e3) nextOffset = 5e3;
      playerControllerRef.current.setSubtitleOffsetMs(nextOffset);
      showToast("Subtitle sync: " + (nextOffset >= 0 ? "+" : "") + nextOffset + "ms");
    }, [playerSnapshot.subtitleOffsetMs, showToast]);
    const handleResetSubOffset = q2(() => {
      playerControllerRef.current.resetSubtitleOffset();
      showToast("Subtitle sync reset");
    }, [showToast]);
    const handleUpdateSubtitleAppearance = q2(appearance => {
      handleSavePreferences({
        ...preferences,
        subtitle: appearance
      }, true);
    }, [handleSavePreferences, preferences]);
    const handleSwitchSource = q2(source => {
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current.switchSource(source).catch(err => {
        showToast("Source switch failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [showToast, wakeHud]);
    const handleRetryPlayback = q2(() => {
      wakeHud(true);
      playerControllerRef.current.retryPlayback().catch(err => {
        showToast("Retry failed: " + (err instanceof Error ? err.message : String(err)));
      });
    }, [showToast, wakeHud]);
    const handlePlayNextEpisode = q2(() => {
      const ctrl = playerControllerRef.current;
      const nextEp = ctrl.playbackQueue.advanceToNextEpisode();
      const activeD = ctrl.getActiveDetails() || details;
      if (nextEp && activeD) {
        handlePlayEpisode(activeD, nextEp);
      }
    }, [details, handlePlayEpisode]);
    h2(() => {
      registerTizenKeys();
      connectToServer().then(() => {
        const firstNav = document.querySelector(".nav-btn");
        if (firstNav) firstNav.focus();
      }).catch(() => {
        setView("settings");
      });
      return () => {
        if (playerControllerRef.current) {
          playerControllerRef.current.dispose();
        }
        if (toastTimerRef.current !== null) clearTimeout(toastTimerRef.current);
        if (hudTimerRef.current !== null) clearTimeout(hudTimerRef.current);
      };
    }, []);
    h2(() => {
      if (playerSnapshot.open) {
        if (playerSnapshot.errorMessage) {
          const retryBtn = document.getElementById("btn-error-retry");
          if (retryBtn) retryBtn.focus();
        } else if (playerDrawer !== null) {
          focusFirstInScope(document.getElementById("player-drawer"));
        } else {
          const playBtn = document.getElementById("btn-playpause");
          if (playBtn) playBtn.focus();
        }
      }
    }, [playerDrawer, playerSnapshot.errorMessage, playerSnapshot.open]);
    h2(() => {
      if (sourcePickerDetails) {
        focusFirstInScope(document.getElementById("source-picker-modal"));
      }
    }, [sourcePickerDetails]);
    h2(() => {
      if (externalModal) {
        focusFirstInScope(document.getElementById("external-modal"));
      }
    }, [externalModal]);
    h2(() => {
      function handleBackAction() {
        if (playerSnapshot.open) {
          if (playerDrawer !== null) {
            setPlayerDrawer(null);
            return;
          }
          handleClosePlayer();
          return;
        }
        if (sourcePickerDetails) {
          setSourcePickerDetails(null);
          const btn = document.getElementById("btn-choose-source");
          if (btn) btn.focus();
          return;
        }
        if (externalModal) {
          setExternalModal(null);
          return;
        }
        if (popNavigationHistory()) {
          return;
        }
        exitTizenApp();
      }
      function onKeyDown(e3) {
        const code = e3.keyCode;
        const key = e3.key;
        if (playerSnapshot.open) {
          wakeHud();
        }
        const active = document.activeElement;
        const inInput = active && (active.tagName === "INPUT" || active.tagName === "TEXTAREA");
        if (inInput && (key === "ArrowLeft" || code === 37 || key === "ArrowRight" || code === 39)) {
          return;
        }
        if (code === 10009 || key === "Escape") {
          e3.preventDefault();
          handleBackAction();
          return;
        }
        const scope = getActiveFocusScope({
          playerOpen: playerSnapshot.open,
          playerDrawerOpen: playerDrawer !== null,
          sourcePickerOpen: Boolean(sourcePickerDetails),
          externalModalOpen: Boolean(externalModal)
        });
        if (key === "ArrowLeft" || code === 37) {
          e3.preventDefault();
          moveSpatialFocus("left", scope);
        } else if (key === "ArrowRight" || code === 39) {
          e3.preventDefault();
          moveSpatialFocus("right", scope);
        } else if (key === "ArrowUp" || code === 38) {
          e3.preventDefault();
          moveSpatialFocus("up", scope);
        } else if (key === "ArrowDown" || code === 40) {
          e3.preventDefault();
          moveSpatialFocus("down", scope);
        } else if (code === 10252) {
          if (playerSnapshot.open) playerControllerRef.current.togglePlayPause();
        } else if (code === 415) {
          if (playerSnapshot.open) playerControllerRef.current.play();
        } else if (code === 19) {
          if (playerSnapshot.open) playerControllerRef.current.pause();
        } else if (code === 413) {
          if (playerSnapshot.open) handleClosePlayer();
        } else if (code === 417) {
          if (playerSnapshot.open) playerControllerRef.current.seekRelative(15e3);
        } else if (code === 412) {
          if (playerSnapshot.open) playerControllerRef.current.seekRelative(-15e3);
        } else if (code === 405 && playerSnapshot.open) {
          handleCycleSubtitle();
        } else if (code === 404 && playerSnapshot.open) {
          handleCycleAudio();
        }
      }
      document.addEventListener("keydown", onKeyDown);
      return () => {
        document.removeEventListener("keydown", onKeyDown);
      };
    }, [externalModal, handleClosePlayer, handleCycleAudio, handleCycleSubtitle, playerDrawer, playerSnapshot.open, popNavigationHistory, sourcePickerDetails, wakeHud]);
    const handleBindVideoRef = q2(el => {
      videoElRef.current = el;
    }, []);
    const handleBindSubtitleRef = q2(el => {
      if (playerControllerRef.current) {
        playerControllerRef.current.setSubtitleOverlayTarget(el);
      }
    }, []);
    let sidebarPrevView = "home";
    for (let i3 = historyStack.length - 1; i3 >= 0; i3--) {
      if (historyStack[i3].view !== "details") {
        sidebarPrevView = historyStack[i3].view;
        break;
      }
    }
    return /* @__PURE__ */k("div", {
      id: "app"
    }, /* @__PURE__ */k(Sidebar, {
      activeView: view,
      prevView: sidebarPrevView,
      statusText,
      statusOk,
      activeProfile,
      health,
      onNavigate: navigateTo
    }), /* @__PURE__ */k("main", {
      id: "main-view"
    }, view === "home" ? /* @__PURE__ */k(HomeView, {
      apiClient: apiClientRef.current,
      homeData,
      loading: homeLoading,
      error: homeError,
      onSelectTitle: openTitleDetails,
      onPlayHero: handlePlayHero,
      onRefresh: () => loadHome(profileId, preferences.region),
      onOpenSettings: () => navigateTo("settings")
    }) : null, view === "movies" ? /* @__PURE__ */k(BrowseView, {
      apiClient: apiClientRef.current,
      mediaType: "MOVIE",
      title: "Movies",
      region: preferences.region,
      health,
      onSelectTitle: openTitleDetails,
      onOpenSettings: () => navigateTo("settings")
    }) : null, view === "series" ? /* @__PURE__ */k(BrowseView, {
      apiClient: apiClientRef.current,
      mediaType: "SERIES",
      title: "Series",
      region: preferences.region,
      health,
      onSelectTitle: openTitleDetails,
      onOpenSettings: () => navigateTo("settings")
    }) : null, view === "anime" ? /* @__PURE__ */k(BrowseView, {
      apiClient: apiClientRef.current,
      mediaType: "ANIME",
      title: "Anime",
      region: preferences.region,
      health,
      onSelectTitle: openTitleDetails,
      onOpenSettings: () => navigateTo("settings")
    }) : null, view === "live" ? /* @__PURE__ */k(BrowseView, {
      apiClient: apiClientRef.current,
      mediaType: "LIVE",
      title: "Live",
      region: preferences.region,
      health,
      onSelectTitle: openTitleDetails,
      onPlayLiveChannel: (channel, allChannels) => {
        const idx = allChannels.findIndex(c3 => c3.canonicalId === channel.canonicalId);
        setLiveChannelQueue(allChannels);
        setActiveLiveChannelIndex(idx >= 0 ? idx : 0);
        if (playerControllerRef.current) {
          playerControllerRef.current.playTitle({
            id: channel.canonicalId,
            canonicalId: channel.canonicalId,
            providerId: channel.providerId,
            mediaId: channel.id,
            title: channel.name + (channel.nowPlaying ? " \u2014 " + channel.nowPlaying.title : ""),
            mediaType: "LIVE",
            tags: [channel.group],
            inWatchlist: false,
            resumePositionMs: 0,
            episodes: [],
            providers: []
          }).catch(err => showToast(err instanceof Error ? err.message : String(err)));
        }
      },
      onOpenSettings: () => navigateTo("settings")
    }) : null, view === "library" ? /* @__PURE__ */k(LibraryView, {
      apiClient: apiClientRef.current,
      onSelectTitle: openTitleDetails,
      onOpenSettings: () => navigateTo("settings"),
      onToast: showToast
    }) : null, view === "search" ? /* @__PURE__ */k(SearchView, {
      apiClient: apiClientRef.current,
      region: preferences.region,
      onSelectTitle: openTitleDetails
    }) : null, view === "watchlist" ? /* @__PURE__ */k(WatchlistView, {
      apiClient: apiClientRef.current,
      items: watchlist,
      loading: watchlistLoading,
      error: watchlistError,
      onSelectTitle: openTitleDetails,
      onRemove: handleRemoveWatchlist,
      onRefresh: () => loadWatchlist(profileId),
      onExplore: () => navigateTo("home")
    }) : null, view === "settings" ? /* @__PURE__ */k(SettingsView, {
      serverUrl,
      health,
      activeProfile,
      profiles,
      preferences,
      testMessage: settingsMsg,
      onSwitchProfile: nextProf => {
        setActiveProfile(nextProf);
        const parsed = parseProfilePreferences(nextProf);
        setPreferences(parsed);
        saveLocalPreferences(parsed);
        loadHome(nextProf.id, parsed.region);
        loadWatchlist(nextProf.id);
        showToast("Switched profile to " + nextProf.name);
      },
      onSaveServerUrl: url => {
        connectToServer(url).then(() => showToast("Connected!")).catch(() => void 0);
      },
      onSavePreferences: nextPrefs => handleSavePreferences(nextPrefs, false)
    }) : null, view === "details" ? /* @__PURE__ */k(DetailsView, {
      apiClient: apiClientRef.current,
      details,
      loading: detailsLoading,
      error: detailsError,
      onPlayTitle: handlePlayTitle,
      onPlayEpisode: handlePlayEpisode,
      onOpenSourcePicker: d3 => setSourcePickerDetails(d3),
      onToggleWatchlist: handleToggleWatchlist,
      onToggleWatched: handleToggleWatched,
      onSelectTitle: openTitleDetails,
      onBack: popNavigationHistory,
      onToast: showToast
    }) : null), sourcePickerDetails ? /* @__PURE__ */k(SourcePickerModal, {
      apiClient: apiClientRef.current,
      details: sourcePickerDetails,
      onSelectSource: handleSelectSourceFromPicker,
      onClose: () => {
        setSourcePickerDetails(null);
        const btn = document.getElementById("btn-choose-source");
        if (btn) btn.focus();
      }
    }) : null, enableCommercialOffers && externalModal ? /* @__PURE__ */k("div", {
      id: "external-modal",
      class: "modal",
      role: "dialog",
      "aria-modal": "true",
      "aria-label": "External Playback"
    }, /* @__PURE__ */k("div", {
      class: "modal-box"
    }, /* @__PURE__ */k("h2", null, "External Playback Required"), /* @__PURE__ */k("p", {
      class: "muted",
      style: {
        marginTop: "12px"
      }
    }, externalModal.externalActionLabel, externalModal.externalAppId ? " (App ID: " + externalModal.externalAppId + ")" : ""), /* @__PURE__ */k("button", {
      type: "button",
      class: "focusable primary-btn",
      onClick: () => setExternalModal(null)
    }, "Close"))) : null, /* @__PURE__ */k(PlayerOverlay, {
      snapshot: playerSnapshot,
      hudVisible,
      activeDrawer: playerDrawer,
      onSetDrawer: d3 => {
        setPlayerDrawer(d3);
        wakeHud();
      },
      onTogglePlayPause: () => playerControllerRef.current.togglePlayPause(),
      onSeekRelative: delta => playerControllerRef.current.seekRelative(delta),
      onSelectAudioTrack: handleSelectAudioTrack,
      onSelectSubtitleTrack: handleSelectSubtitleTrack,
      onAdjustSubtitleOffset: handleAdjustSubOffset,
      onResetSubtitleOffset: handleResetSubOffset,
      onUpdateSubtitleAppearance: handleUpdateSubtitleAppearance,
      onSwitchSource: handleSwitchSource,
      onRetryPlayback: handleRetryPlayback,
      onChooseSourceFromError: handleChooseSourceFromError,
      onPlayNextEpisode: handlePlayNextEpisode,
      onZapChannel: liveChannelQueue.length > 1 && activeLiveChannelIndex >= 0 ? delta => {
        const len = liveChannelQueue.length;
        const nextIdx = (activeLiveChannelIndex + delta + len) % len;
        const nextCh = liveChannelQueue[nextIdx];
        setActiveLiveChannelIndex(nextIdx);
        if (playerControllerRef.current && nextCh) {
          playerControllerRef.current.playTitle({
            id: nextCh.canonicalId,
            canonicalId: nextCh.canonicalId,
            providerId: nextCh.providerId,
            mediaId: nextCh.id,
            title: nextCh.name + (nextCh.nowPlaying ? " \u2014 " + nextCh.nowPlaying.title : ""),
            mediaType: "LIVE",
            tags: [nextCh.group],
            inWatchlist: false,
            resumePositionMs: 0,
            episodes: [],
            providers: []
          }).catch(err => showToast(err instanceof Error ? err.message : String(err)));
        }
      } : void 0,
      onClose: () => {
        setLiveChannelQueue([]);
        setActiveLiveChannelIndex(-1);
        handleClosePlayer();
      },
      onUserActivity: () => wakeHud(),
      onBindVideoRef: handleBindVideoRef,
      onBindSubtitleRef: handleBindSubtitleRef
    }), /* @__PURE__ */k("div", {
      id: "toast",
      class: "toast" + (toastMsg ? "" : " hidden")
    }, toastMsg));
  }

  // src/main.tsx
  function mountApp() {
    const root = document.getElementById("app-root");
    if (root) {
      R(k(App, null), root);
    }
  }
  if (document.readyState === "loading") {
    window.addEventListener("DOMContentLoaded", mountApp);
  } else {
    mountApp();
  }
})();